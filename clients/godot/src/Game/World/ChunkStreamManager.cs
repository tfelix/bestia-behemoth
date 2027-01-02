using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Bnet.Message.Entity;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Drives the client half of chunk streaming: answers manifests, decodes payloads, applies patches, and
  /// reports what it holds.
  /// </summary>
  /// <remarks>
  /// Attach as a child of whatever node owns the <see cref="BnetSocket"/> and set
  /// <see cref="SocketPath"/>, or call <see cref="Attach"/> directly.
  ///
  /// <para>
  /// Rendering belongs to <see cref="TerrainRenderer"/>, which this class only tells what changed. The split is
  /// deliberate: everything here is about agreeing with the server on what is held, and none of it should have to
  /// know how a chunk is drawn.
  /// </para>
  ///
  /// <para><b>Decoding runs on worker threads.</b> <c>BnetSocket._Process</c> drains its whole receive queue in one
  /// frame, so a login that streams a hundred and twenty chunks would hand them all over at once. They go through
  /// <see cref="ChunkDecodeQueue{TPayload,TPatch}"/>, which keeps each chunk's patches behind its payload, and
  /// <see cref="DecodesPerFrame"/> of the finished ones are taken in per frame.
  /// </para>
  /// </remarks>
  [GlobalClass]
  public partial class ChunkStreamManager : Node
  {
    [Export] public NodePath SocketPath { get; set; }

    /// <summary>
    /// Decoded chunks taken in per frame. Four at sixty frames a second clears a full view volume in about half a
    /// second, which comfortably outpaces what the server's own send budget delivers.
    /// </summary>
    [Export] public int DecodesPerFrame { get; set; } = 4;

    /// <summary>How many threads decode at once. Few, because the mesher wants the same cores.</summary>
    [Export] public int DecodeJobs { get; set; } = 2;

    /// <summary>Print a line per chunk. Useful while there is nothing to look at; noisy once there is.</summary>
    [Export] public bool VerboseChunkLog { get; set; } = false;

    /// <summary>
    /// The renderer to notify, or unset to stream without drawing anything.
    /// </summary>
    /// <remarks>
    /// Optional so that the decode path can still be exercised headlessly, which is how the wire format was
    /// verified before there was anything to look at.
    ///
    /// <para><b>Assigning this replays everything already received</b>, and that is not a convenience - it is
    /// the only thing that makes the renderer work at all. The server sends the world info the instant a
    /// connection authenticates, which is during master selection; the Game scene that owns the renderer does
    /// not exist until a master has been chosen. So the renderer is always attached *after* the message that
    /// configures it has come and gone, and a plain setter would leave it permanently unconfigured -
    /// silently, because an unconfigured renderer discards chunks rather than failing.
    /// </para>
    /// </remarks>
    [Export]
    public TerrainRenderer Renderer
    {
      get => IsUsable(_renderer) ? _renderer : null;

      set
      {
        _renderer = value;

        if (!IsUsable(value))
        {
          return;
        }

        value.Configure(Store, WorldInfo);

        // Anything decoded before the renderer existed is held but undrawn, and no further message will
        // mention it. Without this a player sees terrain only from wherever they happen to walk next.
        foreach (var key in Store.HeldKeys())
        {
          value.Invalidate(key);
        }

        // Same argument, and the marks need it more: the server re-sends a column's layers only when its
        // ground changes again, which for a burn scar left years ago in world time is never.
        foreach (var column in _marks.Columns)
        {
          var cells = _marks.CellsOf(column);
          if (cells != null)
          {
            value.WriteGroundMarks(column.X, column.Y, cells);
          }
        }

        // The prints are read from the ring itself, so handing it over redraws them.
        value.StampSource = _marks;
        value.BloodSource = _marks;
        value.Clock = _clock;

        foreach (var column in _fire.Columns)
        {
          _fire.CellsOf(column, _fireCells);
          value.WriteGroundFire(column, _fireCells);
        }
      }
    }

    private TerrainRenderer _renderer;

    /// <summary>
    /// Draws what stands on the terrain, or null in a headless test.
    /// </summary>
    /// <remarks>
    /// Nullable and separate from <see cref="Renderer"/> deliberately: the two have independent lifecycles on
    /// the wire - a chunk payload and its static batch are separate messages - and a client that can draw
    /// ground but has no prop meshes yet is a legitimate state during development.
    ///
    /// <para><b>Assigning this replays every batch still held</b>, for exactly the reason
    /// <see cref="Renderer"/> does, and it needs its own buffer to replay from because a static batch is not
    /// stored anywhere else. <see cref="Store"/> holds decoded terrain and can re-render it on demand; a prop
    /// batch is a one-shot message the server does not repeat until the column is re-materialised, so
    /// whatever arrived before the Game scene existed would otherwise be lost until the player wandered out
    /// of the view volume and back.
    /// </para>
    /// </remarks>
    [Export]
    public StaticEntityRenderer StaticEntities
    {
      get => IsUsable(_staticEntities) ? _staticEntities : null;

      set
      {
        _staticEntities = value;

        if (!IsUsable(value))
        {
          return;
        }

        value.Configure(Store, WorldInfo);
        value.Structures = _structures;

        // A new renderer has drawn nothing, whatever the last one was given. Cleared before the replay so the
        // "already drawn" guard in ApplyStatics cannot skip a column on behalf of a renderer that is gone.
        _propGround.Clear();

        foreach (var column in _staticBatches.Keys)
        {
          ApplyStatics(column);
        }
      }
    }

    private StaticEntityRenderer _staticEntities;

    /// <summary>
    /// The latest static batch for each column still held, so a late-attached renderer can be caught up.
    /// </summary>
    /// <remarks>
    /// Keyed by <see cref="ChunkKey.Column"/>, which is what the server addresses a batch with, and dropped
    /// when the client holds no slab of that column - see the prune in <see cref="OnManifest"/>. It cannot be
    /// keyed or dropped per slab: a column is typically held through one slab and its batch describes the
    /// whole of it.
    /// </remarks>
    private readonly Dictionary<ChunkKey, ChunkStaticEntitiesSMSG> _staticBatches = new();

    /// <summary>The cells of the building pieces held, so a step is predicted the way the server walks it.</summary>
    private readonly StructureCells _structures = new();

    /// <summary>
    /// The building pieces of each held column, by piece id. They arrive apart from the static batch and are drawn
    /// with it: see <see cref="BatchWithPieces"/>.
    /// </summary>
    private readonly Dictionary<ChunkKey, Dictionary<long, ChunkStaticEntitiesSMSG.Entry>> _pieces = new();

    /// <summary>The pitched roofs over the column's prefab buildings, drawn with its pieces.</summary>
    private readonly Dictionary<ChunkKey, List<PitchedRoof.Spec>> _roofs = new();

    /// <summary>Column -> the ground each of its prefab buildings covers.</summary>
    private readonly Dictionary<ChunkKey, List<BuildingFootprint>> _buildings = new();

    /// <summary>The building the player is in, or null.</summary>
    private BuildingFootprint _entered;

    /// <summary>Pieces came or went since <see cref="_entered"/> was worked out.</summary>
    private bool _enteredIsStale;

    /// <summary>
    /// The column's flat roof pieces that a pitched roof is drawn over instead, and the pieces sent as unseen. They
    /// still decide walking, sight and shelter; they are only not drawn.
    /// </summary>
    private readonly Dictionary<ChunkKey, HashSet<long>> _undrawn = new();

    /// <summary>
    /// Which slabs' props of each column were handed to the renderer. A batch can have props in more than one - a
    /// crystal in a cave and a tree on the roof of it - and those slabs arrive on separate messages.
    /// </summary>
    private readonly PropGround _propGround = new();

    /// <summary>What is burning in the columns this client holds. Usually nothing.</summary>
    private readonly ClientGroundFire _fire;

    /// <summary>Reused for every column handed to the renderer, so a fire step allocates nothing.</summary>
    private readonly List<FireCell> _fireCells = new();

    /// <summary>
    /// The footprints, wear, blood and scorch of the columns this client holds.
    /// </summary>
    /// <remarks>
    /// Kept as records as well as drawn into the textures, because the renderer may attach long after the
    /// message arrived and the server sends little more: a snapshot on entry, then a rare resync. It also
    /// lays the marks the client can derive itself - see <see cref="RecordFootfall"/> and
    /// <see cref="RecordDeath"/>.
    /// </remarks>
    private readonly ClientGroundMarks _marks;

    /// <summary>Where the marks' Bestia second comes from. Null in a headless test, which then derives no wear.</summary>
    private WorldClock _clock;

    private double _stampSweepIn = StampSweepSeconds;
    private double _levelSweepIn = LevelSweepSeconds;

    /// <summary>So a layers message that beat the rules is complained about once, not per column.</summary>
    private bool _warnedNoRules;

    /// <summary>
    /// Real seconds between looks for prints that expired or faded a step. A print fades in sixteenths of
    /// its lifetime, so looking more often finds nothing new.
    /// </summary>
    private const double StampSweepSeconds = 5.0;

    /// <summary>Real seconds between fading wear and blood, as often as the server's own sweep.</summary>
    private const double LevelSweepSeconds = 60.0;

    /// <summary>
    /// How much faster prints fade while snow falls at full rate: fresh snow fills them in. Prints age on a
    /// clock that runs ahead by this much, so a print laid after the snow stopped is not filled by it.
    /// </summary>
    private const double SnowFillSpeedup = 9.0;

    private double _printClockLeadMillis;

    /// <summary>Set by whoever creates both. Without it prints only fade with age.</summary>
    public WeatherState Weather { get; set; }

    public ChunkStreamManager()
    {
      var host = new GroundHost(this);
      _marks = new ClientGroundMarks(WorldLayout.ChunkSize, host, host);
      _fire = new ClientGroundFire(WorldLayout.ChunkSize, host);
      _toDecode = new ChunkDecodeQueue<ChunkDataSMSG, ChunkPatchSMSG>(data =>
      {
        var chunk = data.Decode();
        return (chunk, ChunkBands.Of(chunk, BlockAppearance.Current));
      });
    }

    /// <summary>The world's chunk grid, for the addresses this class derives rather than receives.</summary>
    private ChunkWrap _wrap = ChunkWrap.None;

    /// <summary>The biome of each column a chunk has arrived for, by its worldgen name, keyed by normalised x and y.</summary>
    private readonly Dictionary<(int X, int Y), string> _biomes = new();

    /// <summary>
    /// Whether a renderer reference is still safe to call.
    /// </summary>
    /// <remarks>
    /// The renderer belongs to the Game scene and is freed when that scene is torn down on logout, but this
    /// manager is an autoload and outlives it. A freed Godot object leaves its C# wrapper non-null, so
    /// <c>?.</c> does not protect against it and the next call throws <c>ObjectDisposedException</c> - on the
    /// second login of a session, which is a long way from the code that caused it.
    /// </remarks>
    private static bool IsUsable(Node renderer) =>
      renderer != null && GodotObject.IsInstanceValid(renderer);

    public ClientChunkStore Store { get; } = new();

    public WorldInfoSMSG WorldInfo { get; private set; }

    private BnetSocket _socket;

    private readonly ChunkDecodeQueue<ChunkDataSMSG, ChunkPatchSMSG> _toDecode;

    private int _decoded;
    private int _patched;
    private long _payloadBytes;
    private long _decodedBytes;

    private int _quietAnnouncedColumns;
    private double _announcedStableFor;

    /// <summary>Columns the server's view volume covers, or 0 until the world info has arrived.</summary>
    public int ExpectedColumnCount { get; private set; }

    /// <summary><see cref="WorldLayout.ChunkExtentMetres"/>, reachable from GDScript.</summary>
    /// <remarks>
    /// GDScript cannot reach a C# static class, so <c>world_load_watcher.gd</c> - which needs a distance in
    /// chunks as metres - asks this node, which it already holds.
    /// </remarks>
    public float ChunkExtentMetres => (float)WorldLayout.ChunkExtentMetres;

    /// <summary>How much of the view volume around the player is delivered, 0..1.</summary>
    /// <remarks>
    /// Monotone by construction: un-costed columns count as zero rather than being left out of the
    /// denominator, which is what stops the fraction reading 100% two chunks into a load.
    ///
    /// <para>
    /// Counted on every read rather than once a frame, so the answer does not depend on whether the caller
    /// is processed before or after this node. A cached count is a frame stale, and the frame that matters
    /// is the one a teleport lands in: the manifest has already withdrawn the old view by then, but a stale
    /// count still describes it - complete, and about somewhere the player no longer is.
    /// </para>
    /// </remarks>
    public float ViewLoadProgress
    {
      get
      {
        var (delivered, announced) = Store.ColumnProgress();
        var total = Math.Max(ExpectedColumnCount, announced);

        return total <= 0 ? 0f : Math.Clamp((float)delivered / total, 0f, 1f);
      }
    }

    /// <summary>
    /// The view volume is delivered and drawn: nothing more is coming and nothing is still being built.
    /// </summary>
    /// <remarks>
    /// Entities need no separate test. The server announces one when the chunk it stands in reaches this
    /// client, on the same ordered stream and behind that chunk's payload, so held terrain implies the
    /// entities standing on it have already been dispatched.
    ///
    /// <para>
    /// The quiescence arm covers the case the column count cannot: a world edge, or any column the server
    /// declines to offer, would otherwise hold the count one short for ever. Manifests arrive every tick
    /// while ground is still being costed, so a second of no change cannot be mistaken for a finished load.
    /// </para>
    /// </remarks>
    public bool ViewLoadComplete
    {
      get
      {
        if (WorldInfo == null || DecodeBacklog > 0 || !(Renderer?.IsIdle ?? true) || StaticEntities is { Backlog: > 0 })
        {
          return false;
        }

        var (delivered, announced) = Store.ColumnProgress();

        if (ExpectedColumnCount > 0 && delivered >= ExpectedColumnCount)
        {
          return true;
        }

        return announced > 0 && delivered == announced && _announcedStableFor >= AnnouncedQuietSeconds;
      }
    }

    /// <summary>Chunk payloads received and not yet taken in.</summary>
    public int DecodeBacklog => _toDecode.Count;

    /// <summary>
    /// Everything received and not yet drawn: payloads waiting to decode, chunks waiting to be meshed, and columns
    /// of props waiting to be built.
    /// </summary>
    /// <remarks>
    /// The other half of <see cref="ViewLoadProgress"/>, and the reason a loading screen can tell a slow load
    /// from a stalled one. Progress measures what has *arrived*, which reaches 1.0 while the whole view volume
    /// is still an unmeshed pile; this measures what is left to turn into geometry. Between them, something is
    /// happening exactly while one of the two is still moving.
    /// </remarks>
    public int BuildBacklog => _toDecode.Count + (Renderer?.Backlog ?? 0) + (StaticEntities?.Backlog ?? 0);

    /// <summary>How long the announced set must hold still before it counts as all the server intends to offer.</summary>
    private const double AnnouncedQuietSeconds = 1.0;

    public override void _Ready()
    {
      if (SocketPath != null && !SocketPath.IsEmpty)
      {
        Attach(GetNode<BnetSocket>(SocketPath));
      }
    }

    public void Attach(BnetSocket socket)
    {
      if (socket == null)
      {
        GD.PushWarning("ChunkStreamManager has no BnetSocket; chunk streaming will do nothing.");
        return;
      }

      _socket = socket;
      _socket.MessageReceived += OnMessageReceived;
    }

    /// <summary>
    /// Gives the marks a Bestia second to age wear and blood by. Without one only footprints are laid.
    /// </summary>
    public void AttachClock(WorldClock clock)
    {
      _clock = clock;
    }

    public override void _ExitTree()
    {
      if (_socket != null)
      {
        _socket.MessageReceived -= OnMessageReceived;
      }
    }

    public override void _Process(double delta)
    {
      _toDecode.Start(Math.Max(1, DecodeJobs));

      var budget = Math.Max(1, DecodesPerFrame);

      for (var done = 0; done < budget && _toDecode.TryTake(out var landed); done++)
      {
        Land(landed);
      }

      AgeAnnouncedQuiet(delta);
      _printClockLeadMillis += delta * 1000.0 * SnowFillSpeedup * (Weather?.SnowRate ?? 0.0f);
      SweepMarks(delta);
      _fire.Sweep(GroundFireClock.Now);
    }

    /// <summary>
    /// Expires prints and fades wear and blood, and redraws only the columns where that changed what is seen.
    /// </summary>
    private void SweepMarks(double delta)
    {
      _stampSweepIn -= delta;
      if (_stampSweepIn <= 0.0)
      {
        _stampSweepIn = StampSweepSeconds;
        _marks.AgeStamps();
      }

      _levelSweepIn -= delta;
      if (_levelSweepIn <= 0.0)
      {
        _levelSweepIn = LevelSweepSeconds;
        _marks.AgeLevels();
      }
    }

    /// <summary>
    /// Ages the "the server has stopped offering" timer <see cref="ViewLoadComplete"/> falls back on.
    /// </summary>
    /// <remarks>
    /// The one part of the load state that cannot be answered on demand. Its staleness is harmless in the
    /// direction that matters: a frame-old count can only reset the timer early, never age it past a second
    /// it has not run for.
    /// </remarks>
    private void AgeAnnouncedQuiet(double delta)
    {
      var announced = Store.ColumnProgress().Announced;

      _announcedStableFor = announced == _quietAnnouncedColumns ? _announcedStableFor + delta : 0.0;
      _quietAnnouncedColumns = announced;
    }

    private void OnMessageReceived(ISMSG message)
    {
      switch (message)
      {
        case WorldInfoSMSG info:
          OnWorldInfo(info);
          break;

        case ChunkManifestSMSG manifest:
          OnManifest(manifest);
          break;

        case ChunkDataSMSG data:
          RecordBiome(data);
          _toDecode.Add(data.Key, data);
          break;

        case ChunkPatchSMSG patch:
          if (!_toDecode.TryDefer(patch.Key, patch))
          {
            OnPatch(patch);
          }

          break;

        case ChunkGroundOverlaySMSG overlay:
          _fire.Apply(overlay.Key, overlay.Burning, GroundFireClock.Now);
          break;

        case GroundMarkRulesSMSG rules:
          _marks.SetRules(rules.Rules);
          break;

        case ChunkGroundLayersSMSG layers:
          // Drawn immediately and kept for a renderer that attaches later. Unlike a static batch this does not
          // wait for the chunk to decode: the cells are a grid over a lattice this client already knows the
          // shape of, and the shader samples the texture by world position rather than off the mesh - so a
          // mark needs no geometry and costs no remesh.
          OnGroundLayers(layers);
          break;

        case ChunkGroundStampsSMSG stamps:
          OnGroundStamps(stamps);
          break;

        case ChunkStaticEntitiesSMSG statics:
          // A prop reads the terrain under it to stand on the surface as drawn rather than as rounded, and a
          // batch that lands while its own chunk is still in _toDecode would find nothing there and silently
          // fall back for the whole column. So it waits, and Land applies it - the batch is retained here for
          // late-attaching renderers anyway, so holding it costs nothing. Its models are loaded meanwhile.
          //
          // The key is already a column: the server addresses a batch `ChunkPos(x, y, 0)`. See ApplyStatics
          // for why that must not be handed to the slab-keyed store as it stands.
          _staticBatches[statics.Key.Column] = statics;
          StaticEntities?.Preload(statics.Entries);
          // A batch for a column already drawn replaces it - the zone re-announces a column when a tree falls
          // to its stump or a prop is swapped - so it is drawn again even though no new ground arrived for it.
          _propGround.Forget(statics.Key.Column);
          ApplyStatics(statics.Key.Column);
          break;

        case StaticEntityRemovedSMSG removed:
          OnStaticEntityRemoved(removed);
          break;

        case ChunkStructuresSMSG structures:
          OnStructures(structures);
          break;

        case StructureDeltaSMSG delta:
          OnStructureDelta(delta);
          break;
      }
    }

    private void OnGroundLayers(ChunkGroundLayersSMSG layers)
    {
      var column = layers.Key.Column;
      var merge = _marks.ApplyLayers(column, layers.Layers);

      if (_marks.Rules == null && NeedsRules(layers))
      {
        WarnIfNoRules();
      }

      if (!VerboseChunkLog)
      {
        return;
      }

      LogLevelsDrift("worn", column, merge.Worn);
      LogLevelsDrift("bloodied", column, merge.Bloodied);
    }

    private void OnGroundStamps(ChunkGroundStampsSMSG stamps)
    {
      if (_marks.Rules == null)
      {
        WarnIfNoRules();

        return;
      }

      var column = stamps.Key.Column;
      var merge = _marks.ApplyStamps(column, stamps.Stamps);

      if (VerboseChunkLog && merge.Prior > 0)
      {
        GD.Print(
          $"[ground] stamps {column}: {merge.LocalDropped} local-only print(s) dropped, " +
          $"{merge.SnapshotNew} new from the snapshot, {merge.Prior} held before");
      }
    }

    /// <summary>Whether a message names a layer the client keeps exact levels for, which only the rules can seed.</summary>
    private static bool NeedsRules(ChunkGroundLayersSMSG layers)
    {
      foreach (var entry in layers.Layers)
      {
        if (entry.Layer == GroundLayers.Id.Worn || entry.Layer == GroundLayers.Id.Bloodied)
        {
          return true;
        }
      }

      return false;
    }

    /// <summary>
    /// Logs how far the levels this client derived had drifted from a snapshot, when it had any to compare.
    /// </summary>
    private static void LogLevelsDrift(string layer, ChunkKey column, LevelsMerge merge)
    {
      if (merge.Prior > 0)
      {
        GD.Print(
          $"[ground] {layer} {column}: {merge.Drifted} cell(s) more than 1 level off the snapshot, " +
          $"{merge.Prior} marked before");
      }
    }

    /// <summary>
    /// Says once that a message needing the rules arrived without them. The server sends them right behind the
    /// world info, so this means the stream was cut or the server is older than this client.
    /// </summary>
    private void WarnIfNoRules()
    {
      if (_marks.Rules != null || _warnedNoRules)
      {
        return;
      }

      _warnedNoRules = true;
      GD.PushWarning("[ground] marks arrived before GroundMarkRulesSMSG; footprints, wear and blood are ignored.");
    }

    /// <summary>
    /// Forgets one static entity a chunk we hold used to have.
    /// </summary>
    /// <remarks>
    /// Both halves matter and for different reasons. The renderer is what the player sees; the retained batch
    /// is what a late-attaching renderer is replayed from, so leaving a collected crystal in it would put it
    /// back on screen the next time <c>StaticEntities</c> is set.
    ///
    /// <para>
    /// Silently ignores an id we do not hold. That is the ordinary case for a batch already dropped by the
    /// manifest, and it is why the removal message can be treated as advisory: losing one leaves a prop drawn
    /// that nobody can pick up only until the column reloads, at which point the server omits it anyway.
    /// </para>
    /// </remarks>
    private void OnStaticEntityRemoved(StaticEntityRemovedSMSG removed)
    {
      var column = removed.Key.Column;

      if (!_staticBatches.TryGetValue(column, out var batch))
      {
        return;
      }

      var pruned = batch.Without(removed.EntityId);
      if (pruned == null)
      {
        return;
      }

      _staticBatches[column] = pruned;
      _structures.Remove(column, removed.EntityId);
      StaticEntities?.RemoveEntity(column, removed.EntityId);
    }

    /// <summary>
    /// Draws a column's props once the ground they stand on has been decoded.
    /// </summary>
    /// <remarks>
    /// A prop reads the terrain under it so that it stands on the surface as drawn rather than as rounded, so
    /// a batch has to wait for its ground. Which chunk *is* its ground is the part that was wrong: a batch is
    /// addressed by column - the server sends <c>ChunkPos(x, y, 0)</c> - and that address was being handed
    /// straight to the slab-keyed <see cref="Store"/>, so the test asked whether slab zero was held. Slab
    /// zero is the ground only in the bottom 256 m of a world whose slabs are 256 m tall, so anywhere higher
    /// the answer was permanently no and the props were never drawn at all: not on arrival, and not from
    /// <see cref="Land"/> either, which was looking the batch up under its own slab key and missing it.
    ///
    /// <para>
    /// The slab a prop stands in comes from its own global voxel <c>z</c>, which is what the batch carries it
    /// as. Any slab that is held is enough to draw the props in it; the ones whose slab has not arrived are
    /// placed when it does - see <see cref="PropGround"/>.
    /// </para>
    /// </remarks>
    private void ApplyStatics(ChunkKey column)
    {
      if (!_staticBatches.TryGetValue(column, out var batch) || StaticEntities == null)
      {
        return;
      }

      var entries = BatchWithPieces(batch).Entries;
      if (entries.Count == 0)
      {
        // The last of what stood here is gone, which no removal message said if it was a building piece.
        StaticEntities.Remove(column);
        return;
      }

      var ready = _propGround.Take(
        column, entries, key => Store.Get(key) != null, Store.IsAwaited, out var replaces);
      if (ready == null || (ready.Count == 0 && !replaces))
      {
        return;
      }

      if (replaces)
      {
        StaticEntities.SetRoofs(column, _roofs.TryGetValue(column, out var roofs) ? roofs : null);
      }

      StaticEntities.Draw(column, ready, replaces);
    }

    /// <summary>The column's static batch with its building pieces added, which is how the renderer draws them.</summary>
    private ChunkStaticEntitiesSMSG BatchWithPieces(ChunkStaticEntitiesSMSG batch)
    {
      if (!_pieces.TryGetValue(batch.Key.Column, out var pieces) || pieces.Count == 0)
      {
        return batch;
      }

      if (!_undrawn.TryGetValue(batch.Key.Column, out var undrawn) || undrawn.Count == 0)
      {
        return batch.With(pieces.Values);
      }

      var drawn = new List<ChunkStaticEntitiesSMSG.Entry>(pieces.Count);
      var shutDoors = new HashSet<(Vector3I, float)>();
      foreach (var piece in pieces.Values)
      {
        if (!undrawn.Contains(piece.EntityId))
        {
          drawn.Add(piece);
        }
        else if (piece.Kind == StructurePieces.Wall)
        {
          shutDoors.Add((piece.Position, piece.Yaw));
        }
      }

      return batch.With(drawn.Select(piece =>
        piece.Kind == StructurePieces.Doorway && shutDoors.Contains((piece.Position, piece.Yaw))
          ? piece with { Variant = PrefabCatalogue.ShutVariant }
          : piece));
    }

    private void OnStructures(ChunkStructuresSMSG structures)
    {
      var column = structures.Key.Column;
      var pieces = new Dictionary<long, ChunkStaticEntitiesSMSG.Entry>(structures.Pieces.Count);
      foreach (var piece in structures.Pieces)
      {
        pieces[piece.EntityId] = piece;
      }

      var roofs = new List<PitchedRoof.Spec>();
      var buildings = new List<BuildingFootprint>();
      var undrawn = new HashSet<long>(structures.Unseen);
      foreach (var placement in structures.Prefabs)
      {
        if (!PrefabCatalogue.Shared.TryGet(placement.PrefabId, out var prefab))
        {
          GD.PushWarning($"No prefab {placement.PrefabId} in {PrefabCatalogue.ResourcePath}; is the client older than the server?");
          continue;
        }

        var pitched = PrefabCatalogue.RoofsOf(prefab, placement.OriginX, placement.OriginY, placement.FloorZ, placement.Turns);
        roofs.AddRange(pitched);
        buildings.Add(BuildingFootprint.Of(prefab, placement));

        foreach (var piece in PrefabCatalogue.EntriesOf(prefab, placement))
        {
          pieces[piece.EntityId] = piece;
          if (pitched.Count > 0 && piece.Kind == StructurePieces.Roof)
          {
            undrawn.Add(piece.EntityId);
          }
        }
      }

      _pieces[column] = pieces;
      _roofs[column] = roofs;
      _buildings[column] = buildings;
      _undrawn[column] = undrawn;
      PiecesChanged(column, pieces);
    }

    private void OnStructureDelta(StructureDeltaSMSG delta)
    {
      var column = delta.Key.Column;
      if (!_pieces.TryGetValue(column, out var pieces))
      {
        // Not held, or its column batch is still on its way and will carry the change.
        return;
      }

      foreach (var id in delta.Removed)
      {
        pieces.Remove(id);
      }

      foreach (var piece in delta.Added)
      {
        pieces[piece.EntityId] = piece;
      }

      if (delta.Removed.Count > 0 || delta.Added.Count > 0)
      {
        PiecesChanged(column, pieces);
      }
    }

    /// <summary>Re-derives a column's walk cells and redraws it, since its pieces are drawn as part of its batch.</summary>
    private void PiecesChanged(ChunkKey column, Dictionary<long, ChunkStaticEntitiesSMSG.Entry> pieces)
    {
      _structures.ReplaceColumn(column, pieces.Values);
      _enteredIsStale = true;
      _propGround.Forget(column);
      ApplyStatics(column);
    }

    private void OnWorldInfo(WorldInfoSMSG info)
    {
      WorldInfo = info;

      // Cached rather than derived per call: GroundYAt is asked once per entity per frame by entity.gd.
      _wrap = ChunkWrap.Of(info);
      _marks.Wrap = _wrap;

      // Clamped by the world's own width, or a world narrower than the view would name columns twice and
      // leave the loading screen waiting for ground that has already arrived under another spelling.
      var across = 2 * info.ViewRadiusChunks + 1;
      ExpectedColumnCount = SpanOf(across, _wrap.ChunksAcross) * SpanOf(across, _wrap.ChunksDown);

      GD.Print($"[world] {info}");

      if (info.ChunkEngineVersion != ChunkEngine.Version)
      {
        // Said plainly here rather than discovered later, once per chunk, inside the decoder - and it covers
        // the quieter half too: a palette this client disagrees with decodes perfectly and draws the wrong
        // rock, which looks like a rendering bug rather than a version mismatch.
        GD.PushError(
          $"[world] server speaks chunk engine v{info.ChunkEngineVersion}, this client speaks " +
          $"v{ChunkEngine.Version}. Terrain will not decode, or will decode to the wrong materials, " +
          "until the client is updated.");
      }

      // A new world, or a reconnect: nothing held can be assumed to still be right.
      ResetView();

      Renderer?.Configure(Store, info);
      StaticEntities?.Configure(Store, info);
    }

    /// <summary>
    /// Forgets the terrain this client holds, because the server has stopped tracking it.
    /// </summary>
    /// <remarks>
    /// Returning to master selection tears the game world down without the connection going with it, and the
    /// zone drops the subscription as soon as the account has no active entity. Anything kept here past that
    /// point stops receiving patches while still looking current - and still reads as a complete view to
    /// whoever is waiting for the next one to arrive.
    /// </remarks>
    public void ResetView()
    {
      Store.Clear();
      _toDecode.Clear();
      _staticBatches.Clear();
      _pieces.Clear();
      _roofs.Clear();
      _buildings.Clear();
      _entered = null;
      _undrawn.Clear();
      _structures.Clear();
      _propGround.Clear();
      _fire.Clear();
      _marks.Clear();
      StaticEntities?.Clear();
      _biomes.Clear();
    }

    /// <summary>The view's extent along one axis, in columns. <paramref name="worldChunks"/> of 0 means unknown.</summary>
    private static int SpanOf(int viewChunks, int worldChunks) =>
      worldChunks > 0 ? Math.Min(viewChunks, worldChunks) : viewChunks;

    private void OnManifest(ChunkManifestSMSG manifest)
    {
      // A reset manifest can silently drop anything it does not re-list, so the candidates are everything held
      // rather than just what Removed names.
      var candidates = manifest.Reset ? Store.HeldKeys() : manifest.Removed;

      var wanted = Store.Reconcile(manifest);

      foreach (var key in manifest.Removed)
      {
        _toDecode.Drop(key);
      }

      // Dropped after reconciling, so a reset manifest that re-lists a chunk does not tear down geometry it is
      // about to want back. Not gated on a renderer existing, unlike the terrain removal it used to sit
      // inside: the batch buffer has to be pruned whether or not anything is currently drawing, or a renderer
      // attached later would be replayed the contents of columns the client stopped holding long ago.
      foreach (var key in candidates)
      {
        if (Store.Get(key) != null)
        {
          continue;
        }

        Renderer?.Remove(key);

        // Column-scoped state retires when the *column* empties, not when one of its slabs is withdrawn. A
        // batch and an overlay are addressed `(x, y, 0)`, so keying these off the withdrawn slab matched
        // nothing at all above the bottom 256 m of the world: the props of every column a player had ever
        // held stayed in the scene, and the buffer they are replayed from grew for the whole session.
        var column = key.Column;
        if (Store.HoldsColumn(column.X, column.Y))
        {
          continue;
        }

        _staticBatches.Remove(column);
        _pieces.Remove(column);
        _roofs.Remove(column);
        _buildings.Remove(column);
        _enteredIsStale = true;
        _undrawn.Remove(column);
        StaticEntities?.SetRoofs(column, null);
        _structures.DropColumn(column);
        _fire.Drop(column);
        _propGround.Forget(column);
        StaticEntities?.Remove(column);

        // The mark texture wraps, so a column left set would show its marks again on ground half a kilometre
        // away that nothing has ever happened to. Dropping the entry is not enough; the texels have to go.
        _marks.Drop(column);
      }

      if (VerboseChunkLog)
      {
        GD.Print(
          $"[manifest] reset={manifest.Reset} +{manifest.Added.Count} -{manifest.Removed.Count}: " +
          $"holding {Store.HeldCount}, requesting {wanted.Count}");
      }

      if (wanted.Count == 0 || _socket == null)
      {
        return;
      }

      // One message for the lot. The server queues them and serves a few per tick, so there is nothing gained
      // by pacing the asking as well as the answering.
      _socket.SendMessage(new ChunkRequestCMSG(wanted));
    }

    /// <summary>Takes in a decoded chunk, then the patches that arrived while it was being decoded.</summary>
    private void Land(ChunkDecodeQueue<ChunkDataSMSG, ChunkPatchSMSG>.Entry landed)
    {
      var data = landed.Payload;

      // Withdrawn while the payload was on its way or waited here. No later manifest names a chunk that is not
      // announced, so nothing would ever drop it again.
      if (!Store.IsAnnounced(data.Key))
      {
        return;
      }

      if (landed.Failure != null)
      {
        // A payload that will not decode is not something to retry: it would fail identically. Report it and
        // leave the chunk unheld, so the next manifest offers it again.
        GD.PushError($"[chunk] {data.Key} rev {data.Revision} failed to decode: {landed.Failure.Message}");
        return;
      }

      var reach = Store.Put(data.Key, landed.Chunk, data.Revision, landed.Bands);
      Renderer?.Invalidate(data.Key, reach);

      _decoded++;
      _payloadBytes += data.PayloadBytes;
      _decodedBytes += landed.Chunk.Volume * 2;

      if (VerboseChunkLog)
      {
        GD.Print(
          $"[chunk] {data.Key} rev {data.Revision}  {data.PayloadBytes} B" +
          $"{(data.Deflated ? " deflated" : "")} -> {landed.Chunk.Volume} voxels\n" +
          $"        {Store.Describe(data.Key)}");
      }

      foreach (var patch in landed.Patches)
      {
        OnPatch(patch);
      }

      // Anything waiting on this ground can now be stood on it. Ordinary rather than exceptional: the
      // server sends a column's static batch right behind its payload, and decoding takes a few frames, so a
      // batch usually arrives before the chunk it belongs to has landed.
      ApplyStatics(data.Key.Column);
    }

    private void OnPatch(ChunkPatchSMSG patch)
    {
      if (Store.ApplyPatch(patch, out var reach))
      {
        _patched++;
        Renderer?.InvalidateEdited(patch.Key, reach);

        if (VerboseChunkLog)
        {
          GD.Print(
            $"[patch] {patch.Key} rev {patch.FromRevision}->{patch.ToRevision}  " +
            $"{patch.Edits.Length} B, {patch.EditCount} edits\n" +
            $"        {Store.Describe(patch.Key)}");
        }

        return;
      }

      // Either the chunk was never held, or ApplyPatch dropped it - diverged, or the edits would not
      // apply. All are fixed the same way, and only if the server still considers it ours.
      if (Store.IsAnnounced(patch.Key) && _socket != null)
      {
        // The tile is deliberately left drawing while the replacement is in flight. It is stale, but it
        // is one round trip stale and Land re-meshes on arrival - whereas removing it now would open a
        // hole with no collider beneath a player who is, by definition, standing close enough to it to be
        // subscribed.
        GD.Print($"[patch] {patch.Key} not applicable; re-requesting the chunk");
        _socket.SendMessage(new ChunkRequestCMSG(new[] { patch.Key }));
        return;
      }

      // Nothing is coming: the store has dropped this position and no request will refill it. A tile left
      // behind would keep drawing terrain, and answering collision with it, until some later manifest
      // happened to re-list or reset the position - which for a chunk the server has stopped announcing
      // may be never. The renderer must not outlive the store's knowledge, so drop it.
      //
      // Terrain only. The static batch for this column is tracked separately and the server retires it
      // through its own message, so pruning it here would delete props that are still live. The burn mask is
      // left for the same reason and one more: a patch says the *voxels* changed, and a mask is not made of
      // voxels - dropping it here would put a fire out because somebody mined a rock nearby. The next manifest
      // prunes both by the ordinary rule.
      Renderer?.Remove(patch.Key);
    }

    /// <summary>
    /// The worldgen name of the biome under (<paramref name="worldX"/>, <paramref name="worldZ"/>), Godot space, or
    /// an empty string if no chunk of that column has arrived. One answer per chunk column: the server sends the
    /// biome at the column's centre.
    /// </summary>
    public string BiomeAt(float worldX, float worldZ)
    {
      var column = ColumnOf(worldX, worldZ);

      return _biomes.TryGetValue((column.X, column.Y), out var biome) ? biome : "";
    }

    private void RecordBiome(ChunkDataSMSG data)
    {
      if (data.Biome.Length == 0)
      {
        return;
      }

      var column = _wrap.Normalise(new ChunkKey(data.Key.X, data.Key.Y, 0));
      _biomes[(column.X, column.Y)] = data.Biome;
    }

    private ChunkKey ColumnOf(float worldX, float worldZ)
    {
      const float voxelSize = (float)WorldLayout.VoxelSizeMetres;

      var x = Mathf.FloorToInt(worldX / voxelSize / WorldLayout.ChunkSize);
      var y = Mathf.FloorToInt(worldZ / voxelSize / WorldLayout.ChunkSize);

      return _wrap.Normalise(new ChunkKey(x, y, 0));
    }

    /// <summary>
    /// Godot-space y of the terrain surface under (<paramref name="worldX"/>, <paramref name="worldZ"/>), or of the
    /// floor built over it, or <c>NaN</c> if the ground there is not known.
    /// </summary>
    /// <remarks>
    /// The reason this sits on the manager rather than on <see cref="SurfaceProbe"/> where the work happens:
    /// GDScript cannot reach a plain C# object, so <see cref="Store"/> is invisible to <c>entity.gd</c> no matter
    /// how public it is. A method on a <see cref="Node"/> taking and returning floats is the narrowest bridge
    /// that crosses, and it is the right place for the conversion anyway - this class is the one that holds both
    /// the chunks and the <see cref="WorldInfo"/> that says how big a voxel is.
    ///
    /// <para>
    /// Godot is y-up and the server is z-up, so the axes swap here exactly as they do in
    /// <c>PositionComponent.FromProto</c> and in the vertex positions <see cref="SurfaceProbe"/>'s field is built
    /// from.
    /// </para>
    ///
    /// <para>
    /// <paramref name="nearY"/> is what makes the answer local rather than global: pass where the caller thinks
    /// it is, and get back the surface it is standing on rather than the roof of a cave it is inside. A caller
    /// with no better idea can pass its own y, which is what the server said and is never far wrong.
    /// </para>
    /// </remarks>
    public float GroundYAt(float worldX, float worldZ, float nearY)
    {
      if (WorldInfo == null)
      {
        return float.NaN;
      }

      const float voxelSize = (float)WorldLayout.VoxelSizeMetres;

      var surface = SurfaceProbe.ShapedSurfaceAt(
        Store, BlockAppearance.Current, Store.Shores,
        worldX / voxelSize, worldZ / voxelSize, nearY / voxelSize,
        WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _wrap);

      var ground = double.IsNaN(surface) ? float.NaN : (float)(surface * voxelSize);
      var built = BuiltFloorYUnder(new Vector3(worldX, nearY, worldZ));

      return float.IsNaN(ground) || built > ground ? built : ground;
    }

    /// <summary>
    /// As <see cref="BuiltFloorYAt"/>, for a body the server may have rounded up into the voxel over the floor.
    /// </summary>
    private float BuiltFloorYUnder(Vector3 feet)
    {
      var built = BuiltFloorYAt(feet);

      return float.IsNaN(built) ? BuiltFloorYAt(feet + Vector3.Down * (float)WorldLayout.VoxelSizeMetres) : built;
    }

    /// <summary>
    /// Whether a body with its feet at <paramref name="feet"/> stands on a storey that is cut away above the player. One
    /// that stands as high on a hill beside the house does not.
    /// </summary>
    public bool IsOnCutAwayFloor(Vector3 feet) =>
      StaticEntities != null && StaticEntities.IsCutAway(feet) && !float.IsNaN(BuiltFloorYUnder(feet));

    /// <summary>
    /// The height of the water's top over (<paramref name="worldX"/>, <paramref name="worldZ"/>), or <c>NaN</c>
    /// where there is no water. <paramref name="bedY"/> is where a click on the water landed: its bed.
    /// </summary>
    public float WaterTopYAt(float worldX, float worldZ, float bedY)
    {
      if (WorldInfo == null)
      {
        return float.NaN;
      }

      const float voxelSize = (float)WorldLayout.VoxelSizeMetres;

      // The voxel holding the bed's top face, which is the bed block itself.
      var bedZ = (int)Math.Floor(bedY / voxelSize - 0.5);
      var top = SurfaceProbe.WaterTopAt(
        Store, BlockAppearance.Current,
        (long)Math.Floor(worldX / voxelSize), (long)Math.Floor(worldZ / voxelSize), bedZ,
        WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _wrap);

      return top < 0 ? float.NaN : top * voxelSize;
    }

    /// <summary>
    /// The top of the floor or stairs built on the ground at <paramref name="ground"/>, or <c>NaN</c> where it is bare -
    /// see <see cref="StructureCells.FloorTopOn"/>.
    /// </summary>
    public float BuiltFloorYAt(Vector3 ground)
    {
      const float voxelSize = (float)WorldLayout.VoxelSizeMetres;

      return (float)_structures.FloorTopOn(
        (long)Math.Floor(ground.X / voxelSize), (long)Math.Floor(ground.Z / voxelSize), VoxelOf(ground.Y)) * voxelSize;
    }

    /// <summary>
    /// The height of the ground, or of the water or built floor over it, at every tile corner of a square: row by row
    /// along x. One call, because a mark of many tiles asks for hundreds of corners.
    /// </summary>
    /// <param name="corner">The square's lowest corner; its height is where the ground is looked for, and the answer for
    /// a corner that has none.</param>
    /// <param name="perSide">Tile corners along each side.</param>
    public float[] CornerHeights(Vector3 corner, int perSide)
    {
      var heights = new float[perSide * perSide];
      for (var i = 0; i < heights.Length; i++)
      {
        var x = corner.X + i % perSide;
        var z = corner.Z + i / perSide;
        var ground = GroundYAt(x, z, corner.Y);
        if (float.IsNaN(ground))
        {
          heights[i] = corner.Y;
          continue;
        }

        var cover = BuiltFloorYAt(new Vector3(x, ground, z));
        cover = float.IsNaN(cover) ? WaterTopYAt(x, z, ground) : cover;
        heights[i] = float.IsNaN(cover) ? ground : Math.Max(ground, cover);
      }

      return heights;
    }

    /// <summary>
    /// The ore and gem blocks within <paramref name="radiusVoxels"/> of a spot, for Resource Sonar: each as the
    /// Godot position of the block's centre, with its block id in <c>w</c>. Nearest first.
    /// </summary>
    public Vector4[] OreAround(Vector3 worldPosition, int radiusVoxels)
    {
      if (WorldInfo == null || radiusVoxels <= 0)
      {
        return [];
      }

      const double voxelSize = WorldLayout.VoxelSizeMetres;
      var palette = BlockAppearance.Current;
      _oreBlocks ??= OreMask(palette);

      var found = OreSonar.Around(
        Store, _wrap,
        (long)Math.Floor(worldPosition.X / voxelSize), (long)Math.Floor(worldPosition.Z / voxelSize),
        (int)Math.Floor(worldPosition.Y / voxelSize), radiusVoxels,
        block => block < _oreBlocks.Length && _oreBlocks[block], WorldLayout.ChunkSize, WorldLayout.ChunkHeight);

      var marks = new Vector4[found.Count];
      for (var i = 0; i < found.Count; i++)
      {
        var ore = found[i];
        marks[i] = new Vector4(
          (float)((ore.X + 0.5) * voxelSize), (float)((ore.Z + 0.5) * voxelSize), (float)((ore.Y + 0.5) * voxelSize),
          ore.Block);
      }

      return marks;
    }

    /// <summary>The colour <paramref name="blockId"/> is drawn in, so the sonar lights each ore in its own.</summary>
    public Color BlockColour(int blockId) => BlockAppearance.Current.ColourOf((byte)blockId);

    /// <summary>
    /// The colour of the block in <paramref name="voxel"/>, in Godot's axes, for what flies when it is dug. The ground
    /// there if the voxel itself is air, grey where no terrain is held.
    /// </summary>
    public Color BlockColourAt(Vector3 voxel)
    {
      var (x, y, z) = ((long)voxel.X, (long)voxel.Z, (int)voxel.Y);
      var block = OreSonar.BlockAt(Store, _wrap, x, y, z, WorldLayout.ChunkSize, WorldLayout.ChunkHeight);
      if (block <= 0)
      {
        block = SurfaceProbe.BlockAt(Store, x, y, z, WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _wrap);
      }

      return block > 0 ? BlockColour(block) : Colors.Gray;
    }

    /// <summary>Which block ids the sonar shows, read once from the palette's names.</summary>
    private static bool[] _oreBlocks;

    private static bool[] OreMask(BlockAppearance palette)
    {
      var mask = new bool[256];
      for (var id = 0; id < mask.Length; id++)
      {
        mask[id] = OreSonar.IsOreName(palette.NameOf(id));
      }

      return mask;
    }

    /// <summary>
    /// Whether the client holds the terrain column under (<paramref name="worldX"/>, <paramref name="worldZ"/>).
    /// </summary>
    /// <remarks>
    /// Unlike <see cref="GroundYAt"/>, this does not answer "unknown" for an entity that is swimming, so
    /// <c>entity.gd</c> can hide a body that stands beyond the streamed terrain and leave a swimmer alone.
    /// </remarks>
    public bool HoldsGroundAt(float worldX, float worldZ)
    {
      var extent = WorldLayout.ChunkExtentMetres;
      var column = _wrap.Normalise(new ChunkKey((int)Math.Floor(worldX / extent), (int)Math.Floor(worldZ / extent), 0));

      return Store.HoldsColumn(column.X, column.Y);
    }

    /// <summary>
    /// Whether the ground under a body standing at (<paramref name="worldX"/>, <paramref name="worldY"/>,
    /// <paramref name="worldZ"/>) is already drawn.
    /// </summary>
    /// <remarks>
    /// Held is not enough for a jump to land without a loading screen: a held chunk may still wait to be meshed,
    /// and the body would stand on nothing until it is. The voxel under the feet decides, so a cave floor asks
    /// about its own slab rather than the surface's.
    /// </remarks>
    public bool IsDrawnAt(float worldX, float worldY, float worldZ)
    {
      if (WorldInfo == null || _renderer == null)
      {
        return false;
      }

      var extent = WorldLayout.ChunkExtentMetres;
      var floorVoxel = Math.Floor((worldY - 0.5) / WorldLayout.VoxelSizeMetres);
      var slab = (int)Math.Floor(floorVoxel / WorldLayout.ChunkHeight);
      var chunk = _wrap.Normalise(new ChunkKey((int)Math.Floor(worldX / extent), (int)Math.Floor(worldZ / extent), slab));

      return _renderer.HasTile(chunk);
    }

    /// <summary>
    /// Where a step from one tile to the next lands, by the rule the server walks by - see <see cref="WalkRules"/>.
    /// </summary>
    /// <remarks>
    /// Tiles in Godot's axis order, as <c>entity.gd</c> holds them: x and z across, y the height. Returns the floor
    /// the step lands on, <c>NaN</c> when the server would refuse the step, and <c>+Inf</c> when the terrain is not
    /// streamed here and the step has to be taken on trust, as the server takes it.
    /// </remarks>
    public float StepLanding(float fromX, float fromY, float fromZ, float toX, float toZ)
    {
      if (WorldInfo == null)
      {
        return float.PositiveInfinity;
      }

      var step = WalkRules.Check(
        Store, _wrap, WorldLayout.ChunkSize, WorldLayout.ChunkHeight,
        (long)Math.Round(fromX), (long)Math.Round(fromZ), fromY / WorldLayout.VoxelSizeMetres,
        (long)Math.Round(toX), (long)Math.Round(toZ), out var landing, _structures);

      return step switch
      {
        WalkRules.Step.Allowed => (float)(landing * WorldLayout.VoxelSizeMetres),
        WalkRules.Step.Refused => float.NaN,
        _ => float.PositiveInfinity
      };
    }

    private readonly ReachProbe _reach = new();

    /// <summary>
    /// Whether a walker on tile <paramref name="from"/> could walk to <paramref name="to"/>, whose surface is at
    /// <paramref name="to"/>'s y - see <see cref="ReachProbe"/>. Tiles in Godot's axis order, as for
    /// <see cref="StepLanding"/>.
    /// </summary>
    public bool CanReach(Vector3 from, Vector3 to)
    {
      if (WorldInfo == null)
      {
        return true;
      }

      return _reach.CanReach(
        Store, _wrap, _structures, WorldLayout.ChunkSize, WorldLayout.ChunkHeight,
        ((long)Math.Round(from.X), (long)Math.Round(from.Z)), from.Y / WorldLayout.VoxelSizeMetres,
        ((long)Math.Round(to.X), (long)Math.Round(to.Z)), to.Y / WorldLayout.VoxelSizeMetres,
        Time.GetTicksMsec());
    }

    /// <summary>
    /// Where a click on a building walks to, in world space: the floor under the pointer, or for stairs the landing at their
    /// other end. <c>Vector3.Inf</c> where the click is meant for the ground behind: nothing built is in the way, or only
    /// something nobody can walk onto, like the roof of a house seen from outside.
    /// </summary>
    /// <param name="ground">Where the pointer's ray meets the ground.</param>
    /// <param name="walker">The walker's tile, as for <see cref="CanReach"/>.</param>
    public Vector3 BuiltSpotUnderPointer(Vector3 rayFrom, Vector3 rayDirection, Vector3 ground, Vector3 walker)
    {
      if (WorldInfo == null || _structures.PieceCount == 0)
      {
        return Vector3.Inf;
      }

      const float voxel = (float)WorldLayout.VoxelSizeMetres;
      var hit = StructurePointer.FloorOnRay(
        _structures, rayFrom.X / voxel, rayFrom.Z / voxel, rayFrom.Y / voxel,
        rayDirection.X, rayDirection.Z, rayDirection.Y, rayFrom.DistanceTo(ground) / voxel, IsPieceCutAway);
      if (hit == null)
      {
        return Vector3.Inf;
      }

      var spot = StructurePointer.OtherEndOfStairs(
        Store, _wrap, WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _structures, hit.Value, walker.Y / voxel) ?? hit.Value;
      var tile = new Vector3(spot.X, (float)spot.Z * voxel, spot.Y);

      return CanReach(walker, tile) ? new Vector3(spot.X + 0.5f, (float)spot.Z, spot.Y + 0.5f) * voxel : Vector3.Inf;
    }

    private bool IsPieceCutAway(long x, long y, long z) =>
      StaticEntities != null && StaticEntities.IsCutAway(new Vector3(x + 0.5f, z, y + 0.5f) * (float)WorldLayout.VoxelSizeMetres);

    /// <summary>
    /// Whether <paramref name="to"/> is a storey over or under <paramref name="from"/>, with one of them on a built floor:
    /// a straight walk there ends under or over it. Tiles in Godot's axis order.
    /// </summary>
    public bool IsOnOtherStorey(Vector3 from, Vector3 to) =>
      Math.Abs(from.Y - to.Y) > StoreyApartMetres && (!float.IsNaN(BuiltFloorYUnder(from)) || !float.IsNaN(BuiltFloorYUnder(to)));

    /// <summary>Less than the three metres between two floors, by what rounding a walker's height may take off.</summary>
    private const float StoreyApartMetres = 2.5f;

    /// <summary>
    /// The <c>OpError</c> name that refuses a kit of <paramref name="kind"/> at <paramref name="tile"/>, or "" where
    /// it may go - see <see cref="BuildingPlaces"/>. In Godot's axes like <see cref="SnapStructure"/>.
    /// </summary>
    /// <param name="place">The builder's place, which says whether they stand in a settlement and where it ends.</param>
    /// <param name="sites">
    /// Construction sites near the tile, each <c>{"tile": Vector3, "owner": int}</c>. They are entities, not part of
    /// the static batches this manager holds.
    /// </param>
    public string PlacementRefusal(
      int kind, Vector3 tile, long builderMasterId, PlaceComponentSMSG place, Godot.Collections.Array sites)
    {
      BuildingPlaces.Settlement? settlement = place is { InSettlement: true }
        ? new BuildingPlaces.Settlement(place.SettlementCentre, place.SettlementRadius)
        : null;

      return BuildingPlaces.RefusalAt(kind, tile, builderMasterId, settlement, NeighboursOf(tile, sites));
    }

    private IEnumerable<BuildingPlaces.Neighbour> NeighboursOf(Vector3 tile, Godot.Collections.Array sites)
    {
      var reach = Mathf.CeilToInt(BuildingPlaces.AnchorRangeMetres);
      var firstX = Mathf.FloorToInt((tile.X - reach) / WorldLayout.ChunkSize);
      var lastX = Mathf.FloorToInt((tile.X + reach) / WorldLayout.ChunkSize);
      var firstY = Mathf.FloorToInt((tile.Z - reach) / WorldLayout.ChunkSize);
      var lastY = Mathf.FloorToInt((tile.Z + reach) / WorldLayout.ChunkSize);

      for (var x = firstX; x <= lastX; x++)
      {
        for (var y = firstY; y <= lastY; y++)
        {
          if (!_staticBatches.TryGetValue(new ChunkKey(x, y, 0), out var batch))
          {
            continue;
          }

          foreach (var entry in batch.Entries)
          {
            yield return new BuildingPlaces.Neighbour(entry.Kind, entry.Position, entry.OwnerMasterId, IsFinished: true);
          }
        }
      }

      foreach (var site in sites)
      {
        var fields = site.AsGodotDictionary();
        yield return new BuildingPlaces.Neighbour(
          Kind: -1, fields["tile"].AsVector3(), fields["owner"].AsInt64(), IsFinished: false);
      }
    }

    /// <summary>
    /// Opens the building the player at [position] is in, or closes the one they left, and returns whether they are in
    /// one. Called every frame by <c>game.gd</c>.
    /// </summary>
    public bool ShowInside(Vector3 position, float seconds)
    {
      var voxel = WorldLayout.VoxelSizeMetres;
      _entered = BuildingOver(
        (long)Math.Floor(position.X / voxel), (long)Math.Floor(position.Z / voxel), (long)Math.Floor(position.Y / voxel));
      _enteredIsStale = false;
      StaticEntities?.SetCutaway(_entered, position, seconds);

      return _entered != null;
    }

    /// <summary>
    /// The building around someone with their feet in this voxel, or null outside. They go in under a roof, as
    /// <see cref="StructureCells.HasRoofOver"/> tells, and stay in where the next one up is too high for that, as in a
    /// stairwell.
    /// </summary>
    private BuildingFootprint BuildingOver(long x, long y, long feet)
    {
      if (_entered == null && !_structures.HasRoofOver(x, y, feet))
      {
        return null;
      }

      if (_entered != null && !_enteredIsStale && _entered.Covers(x, y, feet))
      {
        return _entered;
      }

      var prefabs = _buildings.Values.SelectMany(buildings => buildings).ToList();

      return prefabs.FirstOrDefault(b => b.Covers(x, y, feet))
        ?? BuildingFootprint.Around(_structures, x, y, feet, (atX, atY) => prefabs.Any(b => b.Contains(atX, atY)));
    }

    /// <summary>
    /// Where a building piece snaps to under a ray from the camera - see <see cref="StructurePlacement"/>.
    /// </summary>
    /// <remarks>
    /// In Godot's axes like <see cref="StepLanding"/>. Returns the piece's first cell in x, y and z, and in w 1 where
    /// it would be taken, 0 where it would be refused, and -1 when the ray meets nothing held to snap to.
    /// </remarks>
    public Vector4 SnapStructure(int kind, Vector3 rayFrom, Vector3 rayDirection, float yaw)
    {
      if (WorldInfo == null)
      {
        return new Vector4(0f, 0f, 0f, -1f);
      }

      var voxel = WorldLayout.VoxelSizeMetres;
      var spot = StructurePlacement.Solve(
        Store, _wrap, WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _structures, kind,
        rayFrom.X / voxel, rayFrom.Z / voxel, rayFrom.Y / voxel,
        rayDirection.X, rayDirection.Z, rayDirection.Y,
        StructurePieces.QuarterTurnsOf(yaw), MaxPlacementDistance / voxel);

      if (spot == null)
      {
        return new Vector4(0f, 0f, 0f, -1f);
      }

      var at = spot.Value;
      return new Vector4(at.X, at.Z, at.Y, at.Valid ? 1f : 0f);
    }

    /// <summary>How far from the camera a building piece is looked for, in metres.</summary>
    private const double MaxPlacementDistance = 80.0;

    /// <summary>
    /// Lays what one footstep leaves on the ground: a print, and wear on the tile and the four beside it.
    /// </summary>
    /// <remarks>
    /// Called by <c>entity.gd</c> once per tile node a walker reaches, from the node it left to the node it
    /// entered. Arguments are in Godot's axes like <see cref="GroundYAt"/>'s: the server's horizontal x and y
    /// are Godot's x and z, and its up is Godot's y. Does nothing until the server's rules have arrived, or
    /// where the ground under the step is not held.
    /// </remarks>
    public void RecordFootfall(long entityId, float fromX, float fromZ, float toX, float toZ, float nearY)
    {
      _marks.Footfall(entityId, VoxelOf(fromX), VoxelOf(fromZ), VoxelOf(toX), VoxelOf(toZ), (int)VoxelOf(nearY));
    }

    /// <summary>
    /// Soaks the pool a death leaves into the ground around a tile. Axes as in <see cref="RecordFootfall"/>.
    /// </summary>
    public void RecordDeath(float worldX, float worldZ, float nearY)
    {
      _marks.Death(VoxelOf(worldX), VoxelOf(worldZ), (int)VoxelOf(nearY));
    }

    /// <summary>
    /// Pushes the grass aside for a body drawn at <paramref name="from"/> last frame and at <paramref name="to"/>
    /// now. A body in a cave pushes nothing: the meadow over it would show where it walks.
    /// </summary>
    public void BrushGrass(Vector3 from, Vector3 to, float radius)
    {
      var grass = Renderer?.Grass;
      if (grass == null || !grass.IsWithinBrushReach(to))
      {
        return;
      }

      const float voxelSize = (float)WorldLayout.VoxelSizeMetres;

      if (!SurfaceProbe.IsCovered(
            Store, (long)Math.Floor(to.X / voxelSize), (long)Math.Floor(to.Z / voxelSize),
            (int)Math.Floor(to.Y / voxelSize), WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _wrap))
      {
        grass.Brush(from, to, radius);
      }
    }

    /// <summary>The voxel a position in metres falls on, rounded to the nearest like the server's tile.</summary>
    private static long VoxelOf(float metres) => (long)Math.Floor(metres / WorldLayout.VoxelSizeMetres + 0.5);

    /// <summary>
    /// What <see cref="ClientGroundMarks"/> asks of this manager, and where it sends what it changed.
    /// </summary>
    /// <remarks>
    /// Separate from the node so its methods are not offered to GDScript, which would see them as part of the
    /// manager.
    /// </remarks>
    private sealed class GroundHost : IGroundWorld, IGroundMarkSink, IGroundFireSink
    {
      private readonly ChunkStreamManager _owner;

      internal GroundHost(ChunkStreamManager owner)
      {
        _owner = owner;
      }

      public long NowMillis => (long)Time.GetTicksMsec() + (long)_owner._printClockLeadMillis;

      public long NowSecond =>
        _owner._clock != null && _owner._clock.IsAnchored() ? _owner._clock.AbsoluteSecond : -1;

      public bool HoldsColumn(ChunkKey column) => _owner.Store.HoldsColumn(column.X, column.Y);

      public int SurfaceBlockAt(long voxelX, long voxelY, int nearZ) => SurfaceProbe.BlockAt(
        _owner.Store, voxelX, voxelY, nearZ, WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _owner._wrap);

      public void StampPressed(ChunkKey column, GroundStamp stamp) =>
        _owner.Renderer?.PressGroundStamp(column, stamp);

      public void StampsChanged(ChunkKey column) => _owner.Renderer?.RefreshGroundStamps(column.X, column.Y);

      public void LevelChanged(ChunkKey column, int cellIndex, GroundLayers.Id layer, int level)
      {
        const int size = WorldLayout.ChunkSize;

        _owner.Renderer?.SetGroundLevel(
          (long)column.X * size + cellIndex % size, (long)column.Y * size + cellIndex / size,
          GroundLayers.ChannelOf(layer), level);
      }

      public void LevelsChanged(ChunkKey column)
      {
        var renderer = _owner.Renderer;
        if (renderer == null)
        {
          return;
        }

        var cells = _owner._marks.CellsOf(column);
        if (cells == null)
        {
          renderer.ClearGroundMarks(column.X, column.Y);
        }
        else
        {
          renderer.WriteGroundMarks(column.X, column.Y, cells);
        }
      }

      public void StainsChanged() => _owner.Renderer?.RefreshBlood();

      public void ColumnDropped(ChunkKey column)
      {
        _owner.Renderer?.ClearGroundMarks(column.X, column.Y);
        _owner.Renderer?.RefreshGroundStamps(column.X, column.Y);
      }

      public void FireChanged(ChunkKey column)
      {
        var renderer = _owner.Renderer;
        if (renderer == null)
        {
          return;
        }

        _owner._fire.CellsOf(column, _owner._fireCells);
        renderer.WriteGroundFire(column, _owner._fireCells);
      }
    }

    /// <summary>A one-line summary of the session so far, for a debug overlay or the console.</summary>
    public string Summary()
    {
      var ratio = _decodedBytes == 0 ? 0.0 : (double)_decodedBytes / Math.Max(1, _payloadBytes);

      return $"chunks held {Store.HeldCount}/{Store.AnnouncedCount} announced, " +
             $"{_decoded} decoded, {_patched} patched, " +
             $"{_payloadBytes / 1024} kB received for {_decodedBytes / 1024} kB of voxels ({ratio:F1}x)";
    }
  }
}
