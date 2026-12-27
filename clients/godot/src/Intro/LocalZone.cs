using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Game.World;
using Protocol;
using Google.Protobuf;
using AuthenticationSuccess = Protocol.AuthenticationSuccess;
using Case = Protocol.Envelope.MessageOneofCase;
using Pong = Protocol.Pong;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The zone the intro runs against: it answers the few messages the intro needs the way zone-server does, and
  /// ignores the rest.
  /// </summary>
  /// <remarks>
  /// The order of replies follows the real zone: <c>ClientMessageHandler</c> and <c>WorldInfoSender</c> on
  /// authentication, <c>SelectMasterHandler</c> on select, <c>GetSelfHandler</c> on get self. The master is
  /// announced only once both its <c>SelfSMSG</c> and the chunk it stands in have gone out, as the server does.
  /// </remarks>
  public sealed class LocalZone : ILocalZone, IIntroStage, IIntroFightWorld
  {
    /// <summary>What the client may send that this zone answers. Everything else it sends is ignored.</summary>
    public static readonly IReadOnlySet<Case> Answered = new HashSet<Case>
    {
      Case.Authentication,
      Case.Ping,
      Case.SelectMaster,
      Case.GetSelf,
      Case.ChunkRequest,
      Case.MoveEntity,
      Case.RequestLogout,
      Case.GetInventory,
      Case.InteractEntity,
      Case.TransferItem,
      Case.LootItem,
      Case.UseItem,
      Case.EquipItem,
      Case.UnequipItem,
      Case.Interact,
      Case.ConversationChoice,
      Case.ActivateSkill,
      Case.AttackEntity,
    };

    /// <summary>Logs from a felled tree, which lie on the ground as items do.</summary>
    public const ulong FirstLogEntityId = 910_000;

    private const int LogsPerTree = 3;

    /// <summary>A stump is a new prop under a new id, as the zone makes it.</summary>
    private const ulong StumpIdOffset = 500_000;

    /// <summary>What a swing of the master's deals, with the hatchet in hand and without.</summary>
    private const uint HatchetDamage = 12;
    private const uint FistDamage = 5;

    /// <summary>status_effects.yml's <c>IMMOBILIZED</c>.</summary>
    public const uint ImmobilizedEffectId = 28;

    /// <summary>zone-server's id of the Fire Ball skill, which the client knows how to draw.</summary>
    public const uint FireBallSkillId = 2028;

    /// <summary>One ball for every level, so a few come down together.</summary>
    private const uint FireBallLevel = 3;

    /// <summary>A chest's slots, as the zone's <c>ChestInteraction</c> opens it.</summary>
    private const uint ChestSlots = 8;

    /// <summary>items.yml's <c>AppleScript</c>: what eating an apple heals.</summary>
    private const uint AppleHeals = 25;

    /// <summary>Same as the zone's <c>chunk-stream.deflate-minimum-bytes</c>.</summary>
    private const int DeflateMinimumBytes = 64;

    /// <summary>08:00 on the first day: the intro starts in the morning.</summary>
    private const double MorningBestiaSeconds = 8 * 3600;

    /// <summary>Slow enough that the light does not visibly move while the intro plays.</summary>
    private const double TimeSpeedFactor = 0.01;

    private const double TickSeconds = 0.05;

    private readonly IntroMap _map;
    private readonly Action<IntroCue> _cue;
    private Action<Envelope> _deliver;

    private double _sinceTick;
    private ulong _tick = 1;

    private bool _selfSent;
    private bool _spawnChunkSent;
    private LocalMover _master;

    private readonly IntroBags _bags = new();
    private uint _health = IntroMaster.WakeUpHealth;

    /// <summary>Items lying on the ground, by their entity id.</summary>
    private readonly Dictionary<ulong, IntroItem> _onTheGround = new() { [IntroHouse.AppleEntityId] = IntroBags.Apple };

    private IntroWoodcutter _chopping;
    private IntroFight _fight;

    /// <summary>The Herald's walks for the story: out of the rift, and all of them after the fight, which moves him itself.</summary>
    private LocalMover _heraldsWalk;

    /// <summary>What happens where his walk ends.</summary>
    private Action _heraldArrives;

    private ulong _nextLogEntityId = FirstLogEntityId;

    /// <summary>The story holds the master where they stand, and orders to walk are not taken.</summary>
    private bool _masterHeld;

    private bool _masterLiesInBed;

    private (long X, long Y) _masterTileTold;

    /// <summary>The burning cells of each column, as indices <c>localY * size + localX</c>: what the client is told.</summary>
    private readonly Dictionary<ChunkKey, HashSet<int>> _burning = new();

    public IntroStory Story { get; }

    /// <param name="cue">Plays a story cue in the intro scene; see <see cref="IIntroStage.Cue"/>.</param>
    public LocalZone(IntroMap map, Action<IntroCue> cue = null)
    {
      _map = map;
      _cue = cue ?? (_ => { });
      Story = new IntroStory(this);
    }

    public void Start(Action<Envelope> deliver)
    {
      _deliver = deliver;
    }

    public void Tick(double deltaSeconds)
    {
      _sinceTick += deltaSeconds;
      while (_sinceTick >= TickSeconds)
      {
        _sinceTick -= TickSeconds;
        _tick++;
        Story.Tick(TickSeconds);
        ChopOnce();
        _fight?.Tick(TickSeconds);
        WalkTheHerald();
        TellTheStoryWhereTheMasterIs();

        var changes = _master?.Tick((float)TickSeconds);
        if (changes is { Count: > 0 })
        {
          SendBatch(IntroMaster.EntityId, changes.ToArray());
        }
      }
    }

    public void Receive(Envelope envelope)
    {
      switch (envelope.MessageCase)
      {
        case Case.Authentication:
          OnAuthentication();
          break;
        case Case.Ping:
          Send(new Envelope { Pong = new Pong() });
          break;
        case Case.SelectMaster:
          OnSelectMaster();
          break;
        case Case.GetSelf:
          OnGetSelf();
          break;
        case Case.ChunkRequest:
          OnChunkRequest(envelope.ChunkRequest);
          break;
        case Case.MoveEntity:
          OnMoveEntity(envelope.MoveEntity);
          break;
        case Case.RequestLogout:
          OnRequestLogout();
          break;
        case Case.GetInventory:
          SendMasterBags();
          break;
        case Case.InteractEntity:
          OnInteractEntity(envelope.InteractEntity.EntityId);
          break;
        case Case.Interact:
          OnInteractEntity(envelope.Interact.EntityId);
          break;
        case Case.AttackEntity:
          OnAttackEntity(envelope.AttackEntity.EntityId);
          break;
        case Case.ConversationChoice:
          Story.OnAnswer(envelope.ConversationChoice.EntityId, envelope.ConversationChoice.TopicId);
          break;
        case Case.ActivateSkill:
          Story.OnSkillUsed();
          break;
        case Case.TransferItem:
          OnTransferItem(envelope.TransferItem);
          break;
        case Case.LootItem:
          OnLootItem(envelope.LootItem.EntityId);
          break;
        case Case.UseItem:
          OnUseItem(envelope.UseItem.PlayerItemId);
          break;
        case Case.EquipItem:
          OnEquipChange(_bags.Equip(envelope.EquipItem.PlayerItemId, envelope.EquipItem.Slot));
          break;
        case Case.UnequipItem:
          OnEquipChange(_bags.Unequip(envelope.UnequipItem.Slot));
          break;
      }
    }

    private void OnAuthentication()
    {
      // No http ticket: the map, emblem and text fetches then skip their requests instead of failing them.
      Send(new Envelope { AuthenticationSuccess = new AuthenticationSuccess() });
      Send(new Envelope { WorldInfo = WorldInfo() });
    }

    private static WorldInfoSMSG WorldInfo() => new()
    {
      Name = "Intro",
      WidthCells = 1,
      HeightCells = 1,
      ChunkEngineVersion = (uint)ChunkEngine.Version,
      ViewRadiusChunks = IntroMap.ViewRadiusChunks,
      WorldAgeBestiaSeconds = MorningBestiaSeconds,
      TimeSpeedFactor = TimeSpeedFactor,
      HoursPerDay = 24,
      DaysPerMonth = 30,
      MonthsPerYear = 4,
      NightEndHour = 4,
      DawnEndHour = 6,
      DuskStartHour = 20,
      NightStartHour = 22
    };

    private void OnSelectMaster()
    {
      Send(new Envelope { Weather = CalmWeather() });
      Send(new Envelope { OwnedBestias = new OwnedBestiasSMSG() });
      Send(new Envelope { ChunkManifest = Manifest() });
    }

    private ChunkManifestSMSG Manifest()
    {
      var manifest = new ChunkManifestSMSG { Reset = true };
      foreach (var key in _map.Keys)
      {
        manifest.Added.Add(new ChunkRef { Pos = PosOf(key), Revision = 0 });
      }

      return manifest;
    }

    private void OnGetSelf()
    {
      Send(new Envelope
      {
        Self = new SelfSMSG
        {
          MasterId = IntroMaster.MasterId,
          MasterEntityId = IntroMaster.EntityId,
          AccountId = IntroMaster.AccountId
        }
      });

      _selfSent = true;
      AnnounceMasterWhenReady();
    }

    private void OnChunkRequest(ChunkRequestCMSG request)
    {
      var spawnKey = ChunkOfTile(IntroMaster.SpawnTile());

      foreach (var pos in request.Chunks)
      {
        var key = new ChunkKey(pos.X, pos.Y, pos.Z);
        var chunk = _map.ChunkAt(key);
        if (chunk == null)
        {
          // The real zone drops a request for anything it did not announce, without an answer.
          continue;
        }

        Send(new Envelope { ChunkData = ChunkData(key, chunk) });

        // After the chunk, as the zone sends them: the client stands each prop on the ground it has decoded.
        var props = _map.PropsIn(key);
        if (props != null)
        {
          Send(new Envelope { ChunkStaticEntities = props });
        }

        // After the props: the client draws built pieces into its column's prop batch.
        var structures = _map.StructuresIn(key);
        if (structures != null)
        {
          Send(new Envelope { ChunkStructures = structures });
        }

        _spawnChunkSent |= key.Equals(spawnKey);
      }

      AnnounceMasterWhenReady();
    }

    private static ChunkDataSMSG ChunkData(ChunkKey key, VoxelChunk chunk)
    {
      var encoded = RleCodec.Encode(chunk);
      var deflate = encoded.Length >= DeflateMinimumBytes;

      return new ChunkDataSMSG
      {
        Pos = PosOf(key),
        Revision = 0,
        Encoding = ChunkEncoding.RleV2,
        Compression = deflate ? ChunkCompression.Deflate : ChunkCompression.None,
        Payload = ByteString.CopyFrom(deflate ? RleCodec.Deflate(encoded) : encoded)
      };
    }

    private void AnnounceMasterWhenReady()
    {
      if (_master != null || !_selfSent || !_spawnChunkSent)
      {
        return;
      }

      _master = new LocalMover(_map, IntroMaster.SpawnTile(), IntroMaster.Speed, Story.ClosedGateAt);
      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Position = new PositionComponent { Position = IntroMaster.SpawnTile() } },
        new ComponentDelta { MasterVisual = IntroMaster.Visual() },
        new ComponentDelta { Speed = new SpeedComponentSMSG { Speed = IntroMaster.Speed } },
        new ComponentDelta { Level = new LevelComponentSMSG { Level = IntroMaster.Level } },
        new ComponentDelta { Health = new HealthComponentSMSG { Current = _health, Max = IntroMaster.MaxHealth } },
        new ComponentDelta { Mana = new ManaComponentSMSG { Current = IntroMaster.MaxMana, Max = IntroMaster.MaxMana } },
        new ComponentDelta { Inventory = _bags.MasterInventory() },
        new ComponentDelta { Equipment = _bags.Equipment() },
        new ComponentDelta { CarryCapacity = _bags.CarryCapacity() });

      SendBatch(IntroDoerthe.EntityId,
        new ComponentDelta { Position = new PositionComponent { Position = TileAt(IntroDoerthe.Tile) } },
        new ComponentDelta { MasterVisual = IntroDoerthe.Visual() },
        new ComponentDelta { WornGear = IntroDoerthe.WornGear() });

      SendBatch(IntroHouse.AppleEntityId,
        new ComponentDelta { Position = new PositionComponent { Position = TileAt(IntroHouse.AppleTile) } },
        new ComponentDelta { Visual = new VisualComponent { Kind = VisualKind.Item, Id = IntroBags.Apple.ItemId } });

      SendBatch(IntroHerald.SigilEntityId,
        new ComponentDelta { Position = new PositionComponent { Position = TileAt(IntroHerald.SigilTile) } },
        new ComponentDelta { Visual = new VisualComponent { Kind = VisualKind.Effect, Id = IntroHerald.SigilEffectId } });

      Story.OnMasterArrived();
    }

    private void OnInteractEntity(ulong entityId)
    {
      if (entityId == IntroHouse.BedId)
      {
        LayTheMasterInBed(!_masterLiesInBed);
        return;
      }

      if (entityId != IntroHouse.ChestId)
      {
        Story.OnTalkTo(entityId);
        return;
      }

      Send(new Envelope
      {
        StorageOpened = new StorageOpenedSMSG { EntityId = entityId, Slots = ChestSlots, Kind = StorageKind.Chest }
      });
      SendBatch(IntroHouse.ChestId, new ComponentDelta { Inventory = _bags.ChestInventory() });
    }

    /// <summary>What the zone's <c>BedScript</c> does.</summary>
    private void LayTheMasterInBed(bool lying)
    {
      if (_masterLiesInBed == lying)
      {
        return;
      }

      _masterLiesInBed = lying;
      var pose = lying
        ? new AnimationComponentSMSG { Kind = AnimationKind.Lie, OnEntityId = IntroHouse.BedId }
        : new AnimationComponentSMSG { Kind = AnimationKind.Idle };
      SendBatch(IntroMaster.EntityId, new ComponentDelta { Animation = pose });
    }

    private void OnTransferItem(TransferItemCMSG transfer)
    {
      var toMaster = transfer.FromEntityId == IntroHouse.ChestId && transfer.ToEntityId == IntroMaster.EntityId;
      var toChest = transfer.FromEntityId == IntroMaster.EntityId && transfer.ToEntityId == IntroHouse.ChestId;
      if (!(toMaster || toChest) || !_bags.Transfer(toMaster, transfer.PlayerItemId))
      {
        return;
      }

      SendBatch(IntroHouse.ChestId, new ComponentDelta { Inventory = _bags.ChestInventory() });
      SendMasterBags();

      if (_bags.ChestIsEmpty)
      {
        Story.OnChestEmptied();
      }
    }

    private void OnLootItem(ulong entityId)
    {
      if (!_onTheGround.Remove(entityId, out var item))
      {
        return;
      }

      _bags.GiveMaster(item);
      Vanish(entityId);
      SendMasterBags();

      if (item.ItemId == IntroBags.Log.ItemId)
      {
        Story.OnLogPickedUp(_bags.MasterCount(IntroBags.Log));
      }
      else if (item.ItemId == IntroBags.Note.ItemId)
      {
        Story.OnNoteRead();
      }
    }

    /// <summary>Clicking a tree orders the master to chop it, and the master keeps swinging until it falls.</summary>
    /// <remarks>
    /// Unlike the zone, this does not check that the master stands within reach: the client walks there before it
    /// sends the order, and the intro has no one to cheat.
    /// </remarks>
    private void OnAttackEntity(ulong entityId)
    {
      if (_fight != null && _fight.Holds(entityId))
      {
        _fight.Attack(entityId);
        return;
      }

      if (!_map.TryFindStandingTree(entityId, out var tile) || _chopping?.TreeId == entityId)
      {
        return;
      }

      if (!_bags.MasterWears(IntroBags.StoneHatchet))
      {
        Story.OnChopWithoutHatchet();
        return;
      }

      // The zone makes a prop an entity the first time something hits it: a position, and health to lose.
      _chopping = new IntroWoodcutter(entityId);
      SendBatch(entityId,
        new ComponentDelta { Position = new PositionComponent { Position = TileAt(((int)tile.X, (int)tile.Y)) } },
        new ComponentDelta { Health = new HealthComponentSMSG { Current = _chopping.Health, Max = IntroWoodcutter.TreeHealth } });
    }

    private void ChopOnce()
    {
      var damage = _chopping?.Tick(TickSeconds) ?? 0;
      if (damage == 0)
      {
        return;
      }

      var treeId = _chopping.TreeId;
      Send(new Envelope
      {
        DamageEntity = new DamageEntitySMSG
        {
          EntityId = treeId, SourceEntityId = IntroMaster.EntityId, Damage = damage, Type = DamageType.Normal
        }
      });
      SendBatch(treeId,
        new ComponentDelta { Health = new HealthComponentSMSG { Current = _chopping.Health, Max = IntroWoodcutter.TreeHealth } });

      if (_chopping.IsFelled)
      {
        _chopping = null;
        Fell(treeId);
      }
    }

    /// <summary>The tree goes, its stump stays, and its logs fall around the stump.</summary>
    private void Fell(ulong treeId)
    {
      _map.TryFindStandingTree(treeId, out var tile);
      Vanish(treeId);
      Send(new Envelope { ChunkStaticEntities = _map.FellTree(treeId, treeId + StumpIdOffset) });

      var around = new[] { (1, 1), (-1, 1), (0, 2) };
      foreach (var (dx, dy) in around[..LogsPerTree])
      {
        var logId = _nextLogEntityId++;
        _onTheGround[logId] = IntroBags.Log;
        SendBatch(logId,
          new ComponentDelta { Position = new PositionComponent { Position = TileAt(((int)tile.X + dx, (int)tile.Y + dy)) } },
          new ComponentDelta { Visual = new VisualComponent { Kind = VisualKind.Item, Id = IntroBags.Log.ItemId } });
      }
    }

    private void OnUseItem(ulong playerItemId)
    {
      if (playerItemId == IntroBags.Note.PlayerItemId && _bags.MasterHolds(IntroBags.Note))
      {
        Story.OnNoteRead();
        return;
      }

      if (playerItemId != IntroBags.Apple.PlayerItemId || !_bags.TakeFromMaster(playerItemId))
      {
        return;
      }

      _health = Math.Min(IntroMaster.MaxHealth, _health + AppleHeals);
      SendMasterHealth();
      SendMasterBags();
      Story.OnAppleEaten();
    }

    private void OnEquipChange(bool changed)
    {
      if (!changed)
      {
        return;
      }

      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Equipment = _bags.Equipment() },
        new ComponentDelta { WornGear = _bags.WornGear() });
      SendMasterBags();
    }

    private void SendMasterBags() => SendBatch(IntroMaster.EntityId,
      new ComponentDelta { Inventory = _bags.MasterInventory() },
      new ComponentDelta { CarryCapacity = _bags.CarryCapacity() });

    public void BreakTheSky() => Send(new Envelope { Weather = DoomWeather(doomLevel: 3) });

    public void DeepenTheDoom() => Send(new Envelope { Weather = DoomWeather(doomLevel: 4) });

    /// <summary>No storm and no doom, which is also what makes the thunder stop.</summary>
    private static WeatherSMSG CalmWeather() => new()
    {
      Kind = WeatherKind.WeatherClear,
      CloudCover = 0.2f,
      WindSpeed = 2.0f,
      TemperatureCelsius = 16.0f
    };

    private static WeatherSMSG DoomWeather(int doomLevel) => new()
    {
      Kind = WeatherKind.WeatherThunderstorm,
      Intensity = 0.9f,
      CloudCover = 1.0f,
      WindSpeed = 14.0f,
      TemperatureCelsius = 11.0f,
      GroundWetness = 0.6f,
      // The violet of a world tearing open, as the rifts that come for it.
      DoomKind = "VOID_TEAR",
      DoomLevel = doomLevel
    };

    public void CueAt(string name, (int X, int Y) tile) => _cue(new IntroCue(name, tile));

    public void DropFireball((int X, int Y) tile) => Send(new Envelope
    {
      SkillFx = new SkillFxSMSG { SkillId = FireBallSkillId, SkillLevel = FireBallLevel, At = TileAt(tile) }
    });

    public void Ignite((int X, int Y) tile, int radius)
    {
      var touched = new HashSet<ChunkKey>();
      for (var dy = -radius; dy <= radius; dy++)
      for (var dx = -radius; dx <= radius; dx++)
      {
        var (x, y) = (tile.X + dx, tile.Y + dy);
        var column = ChunkOfTile(new Vec3 { X = x, Y = y, Z = IntroMap.GroundZ });
        if (!_burning.TryGetValue(column, out var cells))
        {
          _burning[column] = cells = new HashSet<int>();
        }

        cells.Add(Mod(y, WorldLayout.ChunkSize) * WorldLayout.ChunkSize + Mod(x, WorldLayout.ChunkSize));
        touched.Add(column);
      }

      foreach (var column in touched)
      {
        Send(new Envelope { ChunkGroundOverlay = BurningOf(column) });
      }
    }

    /// <summary>A column's whole burning mask, one bit per cell, lowest bit first, as the zone encodes it.</summary>
    private ChunkGroundOverlaySMSG BurningOf(ChunkKey column)
    {
      var mask = new byte[WorldLayout.ChunkSize * WorldLayout.ChunkSize / 8];
      foreach (var index in _burning[column])
      {
        mask[index >> 3] |= (byte)(1 << (index & 7));
      }

      return new ChunkGroundOverlaySMSG
      {
        Pos = PosOf(column),
        Encoding = ChunkGroundOverlayEncoding.BitmaskV1,
        Burning = ByteString.CopyFrom(mask)
      };
    }

    private void HoldMaster()
    {
      _masterHeld = true;
      _chopping = null;
      _master?.Stop();
    }

    /// <summary>
    /// A speed of zero is what keeps the client from walking ahead of the refused order, as it does under the
    /// zone's own root.
    /// </summary>
    public void RootMaster()
    {
      HoldMaster();
      var rooted = new StatusEffectListSMSG();
      rooted.Effects.Add(new StatusEffectEntry
      {
        EffectId = ImmobilizedEffectId,
        Level = 1,
        RemainingSeconds = float.PositiveInfinity,
        Debuff = true
      });
      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Effects = rooted },
        new ComponentDelta { Speed = new SpeedComponentSMSG { Speed = 0f } });
    }

    public void FreeMaster()
    {
      _masterHeld = false;
      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Effects = new StatusEffectListSMSG() },
        new ComponentDelta { Speed = new SpeedComponentSMSG { Speed = IntroMaster.Speed } });
    }

    public void OpenRifts()
    {
      var tiles = new[] { IntroHerald.RiftTile }.Concat(IntroHerald.PortalTiles).ToArray();
      for (var i = 0; i < tiles.Length; i++)
      {
        OpenRift(IntroHerald.FirstRiftEntityId + (ulong)i, tiles[i]);
      }
    }

    private void OpenRift(ulong entityId, (int X, int Y) tile) => SendBatch(entityId,
      new ComponentDelta { Position = new PositionComponent { Position = TileAt(tile) } },
      new ComponentDelta { Visual = new VisualComponent { Kind = VisualKind.Structure, Id = IntroHerald.RiftGateKind } });

    public void BeginFight()
    {
      FreeMaster();
      _heraldsWalk = null;
      _fight = new IntroFight(this, _map);
      _fight.Start();
    }

    public void BringTheHerald()
    {
      var from = _heraldsWalk.Position;
      var before = _fight.BeforeTheMaster(from, IntroHerald.Reach);
      var tiles = Math.Max(Math.Abs(from.X - before.X), Math.Abs(from.Y - before.Y));
      Vanish(IntroHerald.SigilEntityId);
      var speed = Math.Max(IntroFight.HeraldSpeed, (float)(tiles / IntroHerald.ApproachSeconds));
      SendTheHeraldTo(before, from, speed, Story.OnHeraldBeforeTheMaster);
    }

    public void StabTheMaster()
    {
      _health = 0;
      SendMasterHealth();
    }

    public void LayTheMasterDown()
    {
      Vanish(IntroHerald.EntityId);
      for (var i = 0; i <= IntroHerald.PortalTiles.Length; i++)
      {
        Vanish(IntroHerald.FirstRiftEntityId + (ulong)i);
      }

      Send(new Envelope { Weather = CalmWeather() });
      _master.Place(TileAt(IntroHerald.MasterTile));
      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Position = new PositionComponent { Position = _master.Position } },
        new ComponentDelta { Dead = new DeadComponentSMSG { Removed = false } });
    }

    public void RaiseTheMaster()
    {
      _health = IntroMaster.MaxHealth;
      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Dead = new DeadComponentSMSG { Removed = true } },
        new ComponentDelta { Mana = new ManaComponentSMSG { Current = IntroMaster.StolenMana, Max = IntroMaster.StolenMana } });
      SendMasterHealth();
      OpenRift(IntroHerald.FirstRiftEntityId, IntroHerald.RiftTile);
      ShowTheHerald(TileAt(IntroHerald.Tile), IntroHerald.RushSpeed);
    }

    public void SendTheHerald() =>
      SendTheHeraldTo(_master.Position, TileAt(IntroHerald.Tile), IntroHerald.RushSpeed, null);

    public void HoldTheHerald() => _heraldsWalk?.Stop();

    public void ThrowTheHerald()
    {
      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Mana = new ManaComponentSMSG { Current = 0, Max = IntroMaster.StolenMana } });
      SendTheHeraldTo(TileAt(IntroHerald.RiftTile), _heraldsWalk?.Position ?? TileAt(IntroHerald.Tile),
        IntroHerald.ThrownSpeed, () => Vanish(IntroHerald.EntityId));
    }

    private void SendTheHeraldTo(Vec3 target, Vec3 from, float speed, Action arrives)
    {
      _heraldsWalk = new LocalMover(_map, from, speed);
      _heraldArrives = arrives;
      SendBatch(IntroHerald.EntityId, new ComponentDelta { Speed = new SpeedComponentSMSG { Speed = speed } });
      _heraldsWalk.Head(target);
    }

    private void SendMasterHealth() => SendBatch(IntroMaster.EntityId,
      new ComponentDelta { Health = new HealthComponentSMSG { Current = _health, Max = IntroMaster.MaxHealth } });

    LocalMover IIntroFightWorld.Master => _master;

    uint IIntroFightWorld.MasterHealth
    {
      get => _health;
      set => _health = value;
    }

    uint IIntroFightWorld.MasterDamage => _bags.MasterWears(IntroBags.StoneHatchet) ? HatchetDamage : FistDamage;

    void IIntroFightWorld.SendBatch(ulong entityId, params ComponentDelta[] components) => SendBatch(entityId, components);

    void IIntroFightWorld.SendDamage(ulong targetId, ulong sourceId, uint damage, DamageType type) => Send(new Envelope
    {
      DamageEntity = new DamageEntitySMSG { EntityId = targetId, SourceEntityId = sourceId, Damage = damage, Type = type }
    });

    void IIntroFightWorld.Vanish(ulong entityId, VanishKind kind) => Vanish(entityId, kind);

    void IIntroFightWorld.OnMasterBeaten()
    {
      _heraldsWalk = _fight.HeraldMover;
      HoldTheHerald();
      Story.OnMasterBeaten();
    }

    public void SummonHerald()
    {
      ShowTheHerald(TileAt(IntroHerald.RiftTile), IntroHerald.EntranceSpeed);
      SendTheHeraldTo(TileAt(IntroHerald.Tile), TileAt(IntroHerald.RiftTile), IntroHerald.EntranceSpeed, null);
    }

    private void ShowTheHerald(Vec3 at, float speed) => SendBatch(IntroHerald.EntityId,
      new ComponentDelta { Position = new PositionComponent { Position = at } },
      new ComponentDelta { Visual = new VisualComponent { Kind = VisualKind.Bestia, Id = IntroHerald.BestiaId } },
      new ComponentDelta { Speed = new SpeedComponentSMSG { Speed = speed } },
      new ComponentDelta { Level = new LevelComponentSMSG { Level = IntroHerald.Level } },
      new ComponentDelta { Health = new HealthComponentSMSG { Current = IntroHerald.Health, Max = IntroHerald.Health } });

    private void WalkTheHerald()
    {
      if (_heraldsWalk == null)
      {
        return;
      }

      var changes = _heraldsWalk.Tick((float)TickSeconds);
      if (changes.Count > 0)
      {
        SendBatch(IntroHerald.EntityId, changes.ToArray());
      }

      if (!_heraldsWalk.IsWalking)
      {
        var arrives = _heraldArrives;
        _heraldArrives = null;
        arrives?.Invoke();
      }
    }

    /// <summary>The story goes by where the master stands; told only when that changes.</summary>
    private void TellTheStoryWhereTheMasterIs()
    {
      if (_master == null)
      {
        return;
      }

      var tile = (_master.Position.X, _master.Position.Y);
      if (tile == _masterTileTold)
      {
        return;
      }

      _masterTileTold = tile;
      Story.OnMasterMoved(tile);
    }

    private static int Mod(int value, int by) => ((value % by) + by) % by;

    public void TakeDoertheAway()
    {
      Vanish(IntroDoerthe.EntityId);
      _onTheGround[IntroDoerthe.NoteEntityId] = IntroBags.Note;
      SendBatch(IntroDoerthe.NoteEntityId,
        new ComponentDelta { Position = new PositionComponent { Position = TileAt(IntroDoerthe.Tile) } },
        new ComponentDelta { Visual = new VisualComponent { Kind = VisualKind.Item, Id = IntroBags.Note.ItemId } });
    }

    public void ShowNote() => Send(new Envelope
    {
      Readable = new ReadableSMSG { SourceEntityId = IntroMaster.EntityId, Text = new TextRef { Key = "INTRO_NOTE" } }
    });

    public void OpenHouseDoor()
    {
      _map.OpenHouseDoor();
      Send(new Envelope { StructureDelta = IntroHouse.DoorOpening() });
    }

    public void OpenGate(IntroGate gate)
    {
      foreach (var delta in _map.OpenGate(gate))
      {
        Send(new Envelope { StructureDelta = delta });
      }
    }

    private void OnMoveEntity(MoveEntity move)
    {
      if (_master != null && move.EntityId == IntroMaster.EntityId && !_masterHeld)
      {
        // Walking away is how a swing is called off, as in the zone.
        _chopping = null;
        _fight?.StopAttacking();
        LayTheMasterInBed(false);

        _master.Move(move);
        if (_master.RefusedAtGate != null)
        {
          Story.OnGateRefused(_master.RefusedAtGate);
        }
      }
    }

    /// <summary>
    /// The master walks against a tile without ordering a walk onto it, as a held stick does: the client already knows
    /// it cannot get there, but only the story knows why a gate is closed.
    /// </summary>
    public void WalkInto(long x, long y)
    {
      if (!_masterHeld && Story.ClosedGateAt(x, y) is { } gate)
      {
        Story.OnGateRefused(gate);
      }
    }

    /// <inheritdoc cref="IntroStory.OnOpeningPlayed"/>
    public void OpeningPlayed() => Story.OnOpeningPlayed();

    /// <inheritdoc cref="IntroStory.OnBladeAbsorbed"/>
    public void BladeAbsorbed() => Story.OnBladeAbsorbed();

    /// <summary>
    /// Logs out at once: the real zone counts down first, but there is nothing in the intro to protect. The
    /// master's removal is what tells the client the logout is done.
    /// </summary>
    private void OnRequestLogout()
    {
      if (_master == null)
      {
        return;
      }

      SendBatch(IntroMaster.EntityId,
        new ComponentDelta { LogoutIntent = new LogoutIntentSMSG { RemainingSeconds = 0f } });

      Vanish(IntroMaster.EntityId);
      _master = null;
    }

    /// <summary>Gone for good, not out of sight: what the client takes as an entity's end.</summary>
    private void Vanish(ulong entityId, VanishKind kind = VanishKind.Gone)
    {
      var batch = NewBatch();
      batch.Updates.Add(new EntityUpdate { EntityId = entityId, Vanish = new VanishEntitySMSG { Kind = kind } });
      Send(new Envelope { StateBatch = batch });
    }

    public void Think(string textKey) => Send(new Envelope
    {
      Conversation = new ConversationSMSG
      {
        SpeakerEntityId = IntroMaster.EntityId,
        SpeakerName = IntroMaster.Name,
        Speech = new TextRef { Key = textKey }
      }
    });

    public void Say(ulong speakerId, string speakerName, IntroTalk talk)
    {
      var conversation = new ConversationSMSG
      {
        SpeakerEntityId = speakerId,
        SpeakerName = speakerName,
        Speech = new TextRef { Key = talk.SpeechKey }
      };
      foreach (var answer in talk.Answers)
      {
        conversation.Options.Add(new ConversationOption
        {
          TopicId = answer.TopicId,
          Line = new TextRef { Key = answer.LineKey },
          Kind = answer.Kind
        });
      }

      Send(new Envelope { Conversation = conversation });
    }

    public void Cue(string name) => _cue(new IntroCue(name));

    private void SendBatch(ulong entityId, params ComponentDelta[] components)
    {
      var update = new EntityUpdate { EntityId = entityId };
      update.Components.Add(components);

      var batch = NewBatch();
      batch.Updates.Add(update);

      Send(new Envelope { StateBatch = batch });
    }

    private StateBatchSMSG NewBatch() =>
      new() { ServerTick = _tick, ServerTimeMs = (ulong)(_tick * TickSeconds * 1000) };

    private void Send(Envelope envelope) => _deliver?.Invoke(envelope);

    private static ChunkKey ChunkOfTile(Vec3 tile) => new(
      (int)Math.Floor((double)tile.X / WorldLayout.ChunkSize),
      (int)Math.Floor((double)tile.Y / WorldLayout.ChunkSize),
      (int)Math.Floor((double)tile.Z / WorldLayout.ChunkHeight));

    private static Vec3 TileAt((int X, int Y) tile) => new() { X = tile.X, Y = tile.Y, Z = IntroMap.GroundZ };

    private static ChunkPos PosOf(ChunkKey key) => new() { X = key.X, Y = key.Y, Z = key.Z };
  }
}
