using System;
using System.Collections.Generic;
using System.Linq;
using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>What the fight acts on: the master, and the wire the local zone sends on.</summary>
  public interface IIntroFightWorld
  {
    LocalMover Master { get; }
    uint MasterHealth { get; set; }

    /// <summary>What a swing of the master's deals: more with the hatchet in hand.</summary>
    uint MasterDamage { get; }

    void SendBatch(ulong entityId, params ComponentDelta[] components);
    void SendDamage(ulong targetId, ulong sourceId, uint damage, DamageType type);
    void Vanish(ulong entityId, VanishKind kind);

    /// <summary>The master can fight no more. It is not death: that comes with the Herald's blade.</summary>
    void OnMasterBeaten();
  }

  /// <summary>
  /// The fight at the stone circle, which the player always loses: rift crawlers pour out of the four small rifts, the
  /// Herald cannot be harmed, every blow of theirs lands hard, and if the master still has health to lose after
  /// <see cref="FinishingBlowSeconds"/>, his last blow takes it. None of the blows kills.
  /// </summary>
  public sealed class IntroFight
  {
    public const ulong FirstCrawlerId = 920_000;

    /// <summary>The bestia table's rift crawler, shown at a low level: the intro's player is level 1.</summary>
    public const ulong CrawlerBestiaId = 76;

    public const uint CrawlerLevel = 4;
    public const uint CrawlerHealth = 30;
    public const double CrawlerSwingSeconds = 4.0;

    /// <summary>A blow of a crawler's or the Herald's lands anywhere in this range, about 15.</summary>
    public const uint LeastBlow = 10;
    public const uint HardestBlow = 20;

    /// <summary>The blows stop here: the master is beaten, and alive.</summary>
    public const uint BeatenHealth = 1;

    public const float CrawlerSpeed = 3.0f;

    /// <summary>One comes out at once; another follows this often, up to <see cref="MostCrawlers"/>.</summary>
    public const int FirstCrawlers = 1;
    public const double CrawlerWaveSeconds = 12.0;
    public const int MostCrawlers = 6;

    public const float HeraldSpeed = 2.0f;
    public const double HeraldJoinsAfterSeconds = 12.0;
    public const double HeraldSwingSeconds = 5.0;

    public const double FinishingBlowSeconds = 85.0;

    public const double MasterSwingSeconds = 1.0;

    /// <summary>Creatures choose a new way to the master this often while they cannot reach them.</summary>
    private const double ChaseSeconds = 0.5;

    private sealed class Fighter
    {
      public ulong Id;
      public LocalMover Mover;
      public uint Health;
      public double SwingSeconds;
      public double UntilSwing;
      public double UntilChase;
      public bool Immune;

      /// <summary>In tiles: how close it comes, and from how far it strikes and is struck.</summary>
      public int Reach = 1;
    }

    private readonly IIntroFightWorld _world;
    private readonly IntroMap _map;
    private readonly Random _random;
    private readonly List<Fighter> _foes = new();
    private readonly Fighter _herald;

    private double _elapsed;
    private double _untilWave = CrawlerWaveSeconds;
    private ulong _nextCrawlerId = FirstCrawlerId;
    private int _nextPortal;

    private Fighter _masterTarget;
    private double _untilMasterSwing;

    public bool IsOver { get; private set; }

    /// <param name="random">Picks how hard each blow lands; tests pass a seeded one.</param>
    public IntroFight(IIntroFightWorld world, IntroMap map, Random random = null)
    {
      _world = world;
      _map = map;
      _random = random ?? new Random();
      _herald = new Fighter
      {
        Id = IntroHerald.EntityId,
        Mover = new LocalMover(map, TileAt(IntroHerald.Tile), HeraldSpeed),
        Health = IntroHerald.Health,
        SwingSeconds = HeraldSwingSeconds,
        Immune = true,
        Reach = IntroHerald.Reach
      };
      _foes.Add(_herald);
    }

    public void Start()
    {
      _world.SendBatch(_herald.Id, new ComponentDelta { Speed = new SpeedComponentSMSG { Speed = HeraldSpeed } });

      for (var i = 0; i < FirstCrawlers; i++)
      {
        SpawnCrawler();
      }
    }

    public bool Holds(ulong entityId) => _foes.Any(f => f.Id == entityId);

    /// <summary>Once the fight is over, the zone walks him on.</summary>
    public LocalMover HeraldMover => _herald.Mover;

    /// <summary>The master swings at a foe until it falls or the master walks away.</summary>
    public void Attack(ulong entityId)
    {
      _masterTarget = _foes.FirstOrDefault(f => f.Id == entityId);
      _untilMasterSwing = 0;
    }

    public void StopAttacking() => _masterTarget = null;

    public void Tick(double deltaSeconds)
    {
      if (IsOver)
      {
        return;
      }

      _elapsed += deltaSeconds;
      SpawnWhenDue(deltaSeconds);

      foreach (var foe in _foes.ToList())
      {
        Chase(foe, deltaSeconds);
        Strike(foe, deltaSeconds);
        if (IsOver)
        {
          return;
        }
      }

      MasterStrikes(deltaSeconds);

      if (_elapsed >= FinishingBlowSeconds && _world.MasterHealth > BeatenHealth)
      {
        Hurt(_herald, _world.MasterHealth);
      }
    }

    private void SpawnWhenDue(double deltaSeconds)
    {
      _untilWave -= deltaSeconds;
      if (_untilWave > 0)
      {
        return;
      }

      _untilWave = CrawlerWaveSeconds;
      if (_foes.Count(f => !f.Immune) < MostCrawlers)
      {
        SpawnCrawler();
      }
    }

    private void SpawnCrawler()
    {
      var portal = IntroHerald.PortalTiles[_nextPortal++ % IntroHerald.PortalTiles.Length];
      var crawler = new Fighter
      {
        Id = _nextCrawlerId++,
        Mover = new LocalMover(_map, TileAt(portal), CrawlerSpeed),
        Health = CrawlerHealth,
        SwingSeconds = CrawlerSwingSeconds,
        UntilSwing = CrawlerSwingSeconds
      };
      _foes.Add(crawler);

      _world.SendBatch(crawler.Id,
        new ComponentDelta { Position = new PositionComponent { Position = crawler.Mover.Position } },
        new ComponentDelta { Visual = new VisualComponent { Kind = VisualKind.Bestia, Id = CrawlerBestiaId } },
        new ComponentDelta { Speed = new SpeedComponentSMSG { Speed = CrawlerSpeed } },
        new ComponentDelta { Level = new LevelComponentSMSG { Level = CrawlerLevel } },
        new ComponentDelta { Health = new HealthComponentSMSG { Current = CrawlerHealth, Max = CrawlerHealth } });
    }

    /// <summary>Creatures walk to the tile beside the master and stop there; the Herald waits a while first.</summary>
    private void Chase(Fighter foe, double deltaSeconds)
    {
      var chasing = !foe.Immune || _elapsed >= HeraldJoinsAfterSeconds;
      if (chasing && !IsBeside(foe))
      {
        foe.UntilChase -= deltaSeconds;
        if (foe.UntilChase <= 0)
        {
          foe.UntilChase = ChaseSeconds;
          foe.Mover.Head(BeforeTheMaster(foe.Mover.Position, foe.Reach));
        }
      }
      else if (foe.Mover.IsWalking && IsBeside(foe))
      {
        foe.Mover.Stop();
      }

      var changes = foe.Mover.Tick((float)deltaSeconds);
      if (changes.Count > 0)
      {
        _world.SendBatch(foe.Id, changes.ToArray());
      }
    }

    private void Strike(Fighter foe, double deltaSeconds)
    {
      foe.UntilSwing -= deltaSeconds;
      if (foe.UntilSwing > 0 || !IsBeside(foe))
      {
        return;
      }

      foe.UntilSwing = foe.SwingSeconds;
      Hurt(foe, (uint)_random.Next((int)LeastBlow, (int)HardestBlow + 1));
    }

    private void Hurt(Fighter foe, uint damage)
    {
      damage = Math.Min(damage, _world.MasterHealth - BeatenHealth);
      _world.MasterHealth -= damage;
      _world.SendDamage(IntroMaster.EntityId, foe.Id, damage, DamageType.Normal);
      _world.SendBatch(IntroMaster.EntityId,
        new ComponentDelta { Health = new HealthComponentSMSG { Current = _world.MasterHealth, Max = IntroMaster.MaxHealth } });

      if (_world.MasterHealth == BeatenHealth)
      {
        End();
      }
    }

    /// <summary>The crawlers have done their work and fade away; the Herald is left with the master.</summary>
    private void End()
    {
      IsOver = true;
      foreach (var crawler in _foes.Where(f => !f.Immune))
      {
        _world.Vanish(crawler.Id, VanishKind.Gone);
      }

      _world.OnMasterBeaten();
    }

    /// <summary>The Herald only ever blocks; a crawler falls after a few blows.</summary>
    private void MasterStrikes(double deltaSeconds)
    {
      _untilMasterSwing -= deltaSeconds;
      var target = _masterTarget;
      if (target == null || _untilMasterSwing > 0 || !IsBeside(target))
      {
        return;
      }

      _untilMasterSwing = MasterSwingSeconds;
      if (target.Immune)
      {
        _world.SendDamage(target.Id, IntroMaster.EntityId, 0, DamageType.Block);
        return;
      }

      var damage = Math.Min(_world.MasterDamage, target.Health);
      target.Health -= damage;
      _world.SendDamage(target.Id, IntroMaster.EntityId, damage, DamageType.Normal);
      _world.SendBatch(target.Id,
        new ComponentDelta { Health = new HealthComponentSMSG { Current = target.Health, Max = CrawlerHealth } });

      if (target.Health == 0)
      {
        _foes.Remove(target);
        _masterTarget = null;
        _world.Vanish(target.Id, VanishKind.Death);
      }
    }

    private bool IsBeside(Fighter foe)
    {
      var at = foe.Mover.Position;
      var master = _world.Master.Position;
      return Math.Max(Math.Abs(at.X - master.X), Math.Abs(at.Y - master.Y)) <= foe.Reach;
    }

    /// <summary>
    /// The tile <paramref name="reach"/> tiles from the master on the side <paramref name="from"/> lies on, so nobody
    /// walks onto them.
    /// </summary>
    public Vec3 BeforeTheMaster(Vec3 from, int reach)
    {
      var master = _world.Master.Position;
      var (dx, dy) = (Math.Sign(from.X - master.X), Math.Sign(from.Y - master.Y));
      if (dx == 0 && dy == 0)
      {
        dy = -1;
      }

      return new Vec3 { X = master.X + dx * reach, Y = master.Y + dy * reach, Z = master.Z };
    }

    private static Vec3 TileAt((int X, int Y) tile) => new() { X = tile.X, Y = tile.Y, Z = IntroMap.GroundZ };
  }
}
