using System.Collections.Generic;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Draws the static entities of each held chunk: trees, ground cover, mana crystals, wound spires.
  /// </summary>
  /// <remarks>
  /// A sibling of <see cref="TerrainRenderer"/> and it keeps the same contract: one node per chunk, removed
  /// when the chunk leaves the manifest, which is what takes a chunk's contents with it.
  ///
  /// <para>
  /// That used to be the <i>only</i> lifecycle rule, on the claim that the server never removes an individual
  /// entity. It does: <see cref="Bnet.Message.Map.StaticEntityRemovedSMSG"/> is how a felled tree or a picked
  /// herb goes away without its chunk being withdrawn, and <c>BnetSocket</c> has dispatched it for some time.
  /// </para>
  ///
  /// <para>
  /// <b>A prop is an entity with a visual on it, drawn without being one.</b> A kind with scenes gets one
  /// instantiated per prop - a tree is one of the imported models under <c>Game/Terrain/Trees/</c>, picked per
  /// tree by <see cref="PropAppearance.Kind.SceneFor"/>. What it deliberately does
  /// <i>not</i> get is the rest of an entity: props never go through <c>EntityManager</c>, which instantiates
  /// a full <c>Entity.tscn</c> - health bar, nameplate, chat bubble, damage numbers, movement prediction -
  /// per entity, and whose <c>get_closest_entity</c> is a linear scan written on the assumption that entity
  /// counts are small. A view volume holds one to seven thousand trees.
  /// </para>
  ///
  /// <para>
  /// <b>Everything that is not a tree is batched, art or no art.</b> A kind with a
  /// <see cref="PropAppearance.Kind.MeshPath"/> is drawn as its own mesh in a <see cref="MultiMesh"/>, and a
  /// kind with neither path is drawn as a placeholder box in exactly the same one - the two differ only in
  /// which mesh goes in and how the transform is scaled. So a chunk costs one draw call per kind, whether
  /// that kind is a thousand tufts of grass or a dozen crystals.
  /// </para>
  ///
  /// <para>
  /// <b>That batching is recent, and the ground cover is what forced it.</b> Collectible kinds used to take a
  /// third path - one <c>Node3D</c>, one <c>MeshInstance3D</c> and one <c>PropPicker</c> area each - on the
  /// argument that the batching was already spent, since a <see cref="MultiMesh"/> instance is not pickable
  /// and a clickable prop needs a collision node regardless. That was a fair trade at one collectible every
  /// 145 m. The ground cover kinds are collectible and run at about twice the tree density, so a view volume
  /// holds on the order of a thousand of them, and a thousand draw calls for the layer the player is least
  /// likely to be looking at is not a trade at all.
  /// </para>
  ///
  /// <para>
  /// <b>What a collectible kind still pays is one <see cref="Area3D"/> per prop, and no more.</b> The mesh
  /// left, the picker stayed: <c>MouseManager</c>'s pending collect uses <c>is_instance_valid</c> on the
  /// picker as its liveness test and <c>global_position</c> as the place to walk to, so a picker is a node
  /// per prop by contract and not by accident. Consolidating those into one area per kind per chunk, with the
  /// click resolved through <c>shape_idx</c> against a slot table, is the next thing here that would pay -
  /// but it is a change to the GDScript collect flow rather than to this file, and it buys a node where the
  /// batching bought a draw call.
  /// </para>
  ///
  /// <para>
  /// Removing one prop out of a batch is what <see cref="Drawn"/> is for. A <see cref="MultiMesh"/> cannot
  /// delete an arbitrary instance - only truncate the tail via <c>VisibleInstanceCount</c> - so a collected
  /// plant's slot is parked at a zero basis and the hole is left in the buffer. That is cheap precisely
  /// because the ledger which finds the slot has to exist anyway, to find the picker.
  /// </para>
  ///
  /// <para>
  /// <b>Columns are built a few milliseconds per frame</b> and shown when they are complete, see <see cref="Draw"/>;
  /// their models are loaded on Godot's own loader threads first.
  /// </para>
  /// </remarks>
  [GlobalClass]
  public partial class StaticEntityRenderer : Node3D
  {
    /// <summary>
    /// What was drawn for one prop, so that prop can be taken away on its own.
    /// </summary>
    /// <remarks>
    /// Both halves are optional and a prop has at least one of them: a tree is a <see cref="Node"/> with no
    /// batch, an ordinary shrub is a batch slot with a picker node, and a wound spire is a batch slot with no
    /// node at all because nothing can click it.
    /// </remarks>
    private readonly struct Drawn
    {
      /// <summary>The scene instance, or the picker area, or null.</summary>
      public Node3D Node { get; init; }

      /// <summary>The multimesh this prop has a slot in, or null for a prop drawn as a scene.</summary>
      public MultiMesh Batch { get; init; }

      /// <summary>Which slot, meaningless without <see cref="Batch"/>.</summary>
      public int Slot { get; init; }

      /// <summary>The click target, which for a prop drawn as a scene is a child of its <see cref="Node"/>.</summary>
      public Area3D Picker { get; init; }
    }

    /// <summary>
    /// Chunk -> the one node holding everything drawn for it.
    /// </summary>
    /// <remarks>
    /// A container per chunk rather than a list of nodes, so that removing a chunk is a single
    /// <c>QueueFree</c> whichever mix of scene instances, multimeshes and pickers it happens to hold.
    /// </remarks>
    private readonly Dictionary<ChunkKey, Node3D> _byChunk = new();

    /// <summary>
    /// One column's props on their way to the screen: all of them, or the ones of a slab whose ground came later.
    /// </summary>
    private sealed class Build
    {
      internal ChunkKey Column { get; init; }

      internal IReadOnlyList<ChunkStaticEntitiesSMSG.Entry> Entries { get; init; }

      /// <summary>Whether it takes the place of what is drawn for the column, rather than being added to it.</summary>
      internal bool Replaces { get; init; }

      /// <summary>What has to be loaded before it can start.</summary>
      internal HashSet<string> Resources { get; init; }

      /// <summary>The node it draws into. Hidden until it is complete if it <see cref="Replaces"/> another.</summary>
      internal Node3D Container { get; set; }

      internal Dictionary<long, Drawn> Ledger { get; set; }

      /// <summary>Props that were taken away before they were drawn.</summary>
      internal HashSet<long> Removed { get; } = new();

      internal bool HasIndoorProps { get; set; }

      internal IEnumerator<bool> Steps { get; set; }
    }

    /// <summary>What is still to be drawn, in the order it is: a slab's props come after the column they join.</summary>
    private readonly List<Build> _builds = new();

    /// <summary>Main-thread time spent on building props per frame, in microseconds.</summary>
    private const ulong BuildMicros = 2000;

    /// <summary>
    /// As <see cref="BuildMicros"/>, with more than <see cref="RushAbove"/> columns to go: after a login or a jump.
    /// </summary>
    private const ulong RushMicros = 6000;

    /// <summary>More columns than walking into a new row of chunks, or two at once, asks for.</summary>
    private const int RushAbove = 24;

    /// <summary>Resource path -> what was loaded from it, or null if it would not load.</summary>
    private readonly Dictionary<string, Resource> _resources = new();

    /// <summary>Paths handed to Godot's loader threads and not collected yet.</summary>
    private readonly HashSet<string> _loading = new();

    /// <summary>The pieces of every building, which say what of one stands in the rain. Without them all of it does.</summary>
    public Mesh.StructureCells Structures { get; set; }

    /// <summary>Column -> the pitched roofs to draw with it; see <see cref="SetRoofs"/>.</summary>
    private readonly Dictionary<ChunkKey, List<PitchedRoof.Spec>> _roofs = new();

    /// <summary>Scene path -> how wide and deep its meshes stand; see <see cref="FootprintOf"/>.</summary>
    private readonly Dictionary<string, Vector2> _sceneFootprints = new();

    /// <summary>Kind -> the material its art is drawn with, built once. Null for a kind that keeps the mesh's.</summary>
    private readonly Dictionary<int, Material> _materials = new();

    /// <summary>Kind -> its placeholder mesh, built once. Only holds kinds with no art at all.</summary>
    /// <remarks>
    /// <c>Godot.Mesh</c> spelled in full, and it has to be: this file's own namespace has a
    /// <c>BestiaBehemothClient.Game.World.Mesh</c> in it - the surface-nets code in <c>Game/World/Mesh/</c> -
    /// which shadows the Godot type and makes the bare name resolve to a namespace.
    /// </remarks>
    private readonly Dictionary<int, Godot.Mesh> _placeholders = new();

    /// <summary>
    /// Chunk -> entity id -> what was drawn for it, so one prop can be removed on its own.
    /// </summary>
    /// <remarks>
    /// A drawing ledger, not a second copy of the world. It answers only "what did I draw for this id"; what
    /// actually stands in a column is <c>ChunkStreamManager</c>'s retained batch, which is pruned in step with
    /// the manifest and is the replay source when a renderer attaches late. Keeping entries here instead would
    /// mean a removal had to be applied to both, or a re-attach would redraw a crystal already collected.
    ///
    /// <para>
    /// Holds <i>every</i> prop, not only the collectible ones. It used to hold only those, on the reading that
    /// nothing else could be removed individually - which was never quite true, since a felled tree is removed
    /// by the same <c>StaticEntityRemovedSMSG</c> and simply found no entry here to act on.
    /// </para>
    /// </remarks>
    private readonly Dictionary<ChunkKey, Dictionary<long, Drawn>> _drawn = new();

    /// <summary>
    /// The script every collectible prop's click target wears, loaded once.
    /// </summary>
    /// <remarks>
    /// The <see cref="TerrainRenderer"/> precedent, for the same reason: the behaviour is a contract - relay
    /// <c>input_event</c> to the mouse state machine, and carry the entity id - and it belongs in one place
    /// rather than being rebuilt per prop from C#.
    /// </remarks>
    private static readonly GDScript PropPicker =
      GD.Load<GDScript>("res://Game/World/prop_picker.gd");

    private static readonly StringName BladeTip = "color";
    private static readonly StringName BladeBase = "color2";
    private static readonly StringName UvVAtTip = "uv_v_at_tip";

    /// <summary>The most a stump model is stretched upwards, whatever its tree's scale. See AddSceneProp.</summary>
    private const float MaxStumpRise = 1.3f;

    /// <summary>Metres, for a kind that has no stump art and draws its stump as a box.</summary>
    private const float StumpPlaceholderHeight = 0.6f;

    /// <summary>
    /// Metres per voxel, so that a prop stands where the ground it was grounded against was drawn.
    /// </summary>
    /// <remarks>
    /// The wire carries voxel coordinates and <see cref="TerrainRenderer"/> scales them by this to reach
    /// Godot units, so anything placed on that terrain has to apply the same factor. Heights and radii do
    /// not: they arrive in metres already, and a Godot unit is a metre.
    /// </remarks>
    private const float VoxelSize = (float)WorldLayout.VoxelSizeMetres;

    /// <summary>A prop this far over the ground, or from the player's feet, is on another storey.</summary>
    private const float HalfStorey = BuildingFootprint.StoreyHeight / 2f;

    /// <summary>The top of an upper storey's floor over the voxel it is built in.</summary>
    private const float FloorThickness = 0.5f;

    /// <summary>What stands in a room, see <see cref="PropAppearance.Kind.Indoors"/>, and its click target.</summary>
    private readonly List<(Node3D Prop, Area3D Picker)> _indoors = new();

    private readonly BuildingCutaway _cutaway = new();
    private BuildingCutawayGlobals _cutawayGlobals;
    private float _playerHeight;

    /// <summary>A column with <see cref="PropAppearance.Kind.Indoors"/> props was drawn: a body may lie in one of them.</summary>
    [Signal]
    public delegate void IndoorPropsDrawnEventHandler();

    /// <summary>A clickable prop is gone from a column that stays: it was gathered, felled or broken, or is redrawn as another.</summary>
    /// <param name="picker">Its click target, which is freed after this.</param>
    /// <param name="model">
    /// The scene it was drawn as, null if it was a slot in a batch. Freed after this, unless a listener gives it
    /// another parent.
    /// </param>
    /// <param name="isNamed">Whether the server took this very prop away, rather than sending the column without it.</param>
    [Signal]
    public delegate void PropGoneEventHandler(long entityId, Area3D picker, Node3D model, bool isNamed);

    /// <summary>
    /// Shows the inside of <paramref name="building"/> by dissolving what stands over the player's storey, or brings it
    /// back where that is null. Takes some frames: to be called in each, with the <paramref name="seconds"/> since the last.
    /// </summary>
    public void SetCutaway(BuildingFootprint building, Vector3 player, float seconds)
    {
      var wasActive = _cutaway.IsActive;
      _playerHeight = player.Y;
      _cutaway.Follow(building, player.Y, seconds);
      if (!wasActive && !_cutaway.IsActive)
      {
        return;
      }

      _cutawayGlobals ??= new BuildingCutawayGlobals(_cutaway);
      _cutawayGlobals.Publish();
      ShowIndoorProps();
    }

    public override void _ExitTree() => BuildingCutawayGlobals.Unpublish();

    /// <summary>Whether <paramref name="position"/> is on a storey over the player that is not drawn for now.</summary>
    public bool IsCutAway(Vector3 position) => _cutaway.IsCut(position);

    /// <summary>Hides the props on the storeys that are cut away, and lets the ones on the player's own be clicked.</summary>
    private void ShowIndoorProps()
    {
      var entered = _cutaway.Entered;
      _indoors.RemoveAll(indoors => !IsInstanceValid(indoors.Prop));
      foreach (var (prop, picker) in _indoors)
      {
        var position = prop.GlobalPosition;
        prop.Visible = !_cutaway.IsCut(position);
        picker.InputRayPickable = entered != null
          && entered.Contains(Mathf.FloorToInt(position.X), Mathf.FloorToInt(position.Z))
          && Mathf.Abs(position.Y - _playerHeight) <= HalfStorey;
      }
    }

    /// <summary>
    /// The terrain a prop is standing on, so its base can be put where that terrain is drawn.
    /// </summary>
    /// <remarks>
    /// See <see cref="GroundedPositionOf"/>. Null in a headless test and until the first
    /// <see cref="Configure"/>, which just means props stand at the height the server sent.
    /// </remarks>
    private ClientChunkStore _store;

    /// <summary>Chunk dimensions, needed to address a voxel from a global coordinate.</summary>
    private const int ChunkSize = WorldLayout.ChunkSize;

    private const int ChunkHeight = WorldLayout.ChunkHeight;

    /// <summary>The world's chunk grid, so a prop next to a seam finds the ground under it.</summary>
    private ChunkWrap _wrap = ChunkWrap.None;

    /// <summary>
    /// Adopts the world's units and the terrain to stand props on. Safe to call with nulls, which keeps the
    /// defaults.
    /// </summary>
    /// <remarks>
    /// Separate from the constructor for the reason <see cref="TerrainRenderer.Configure"/> is: the server
    /// sends <c>WorldInfoSMSG</c> the instant a connection authenticates, which is during master selection,
    /// and the Game scene that owns this renderer does not exist until a master has been chosen. So this is
    /// always called after that message has come and gone, by <c>ChunkStreamManager</c>'s own setter.
    /// </remarks>
    public void Configure(ClientChunkStore store, WorldInfoSMSG worldInfo)
    {
      _store = store;

      if (worldInfo != null)
      {
        _wrap = ChunkWrap.Of(worldInfo);
      }

      Clear();
    }

    /// <summary>
    /// Where a prop stands, in Godot units, with its base on the terrain as drawn rather than as rounded.
    /// </summary>
    /// <remarks>
    /// A prop's z comes off the same <c>ChunkCoords.standingZ</c> an entity's does, so it carries the same
    /// whole-voxel rounding and a tree ends up hovering or half-buried by up to half a metre. Unlike an entity
    /// this is asked once, at placement: a prop does not move, so there is nothing to smooth and nothing to do
    /// per frame.
    ///
    /// <para>
    /// Falls back to the height the server sent when the terrain under the prop is not held. That is not a
    /// hypothetical - a batch can be applied before its own chunk has been decoded - which is why
    /// <c>ChunkStreamManager</c> holds a batch back until the ground is there.
    /// </para>
    ///
    /// <para>
    /// Horizontally the prop is put in the middle of its voxel, not on the corner its coordinate names - a cell
    /// spans <c>[n, n+1]</c>, so a tree placed at the bare coordinate stands on the seam between four of them.
    /// The same offset <c>Entity._apply_position</c> applies, and for the same reason; see <c>TileSpace</c>.
    /// </para>
    /// </remarks>
    private Vector3 GroundedPositionOf(ChunkStaticEntitiesSMSG.Entry entry)
    {
      // Entry.Position is already in Godot's axis order, so y is the vertical one and z is the server's y - which
      // is why the half-voxel centring goes on x and z and the vertical is left to the surface probe below.
      var centre = (Vector3)entry.Position + new Vector3(0.5f, 0f, 0.5f);
      var placed = centre * VoxelSize;

      if (_store == null)
      {
        return placed;
      }

      var surface = Mesh.SurfaceProbe.ShapedSurfaceAt(
        _store, Mesh.BlockAppearance.Current, _store.Shores,
        centre.X, centre.Z, entry.Position.Y, ChunkSize, ChunkHeight, _wrap);

      if (double.IsNaN(surface))
      {
        return placed;
      }

      // Upstairs. The floor itself cannot be asked: the building may belong to a column that is not here yet.
      if (PropAppearance.Of(entry.Kind).Indoors && entry.Position.Y - surface > HalfStorey)
      {
        return placed + new Vector3(0f, FloorThickness, 0f);
      }

      return new Vector3(placed.X, (float)(surface * VoxelSize), placed.Z);
    }

    /// <summary>
    /// Replaces whatever was drawn for this chunk, before it returns. <see cref="Draw"/> is the one for the game.
    /// </summary>
    /// <remarks>
    /// Replaces rather than merges, because a batch is always the whole truth about a column: the server sends
    /// one when a client is given the terrain and does not send incremental changes to it. So a second batch for
    /// a chunk means the column was re-materialised, and the right response is to throw away what was there.
    /// </remarks>
    public void Apply(ChunkStaticEntitiesSMSG batch)
    {
      Remove(batch.Key);

      if (batch.Entries.Count == 0)
      {
        return;
      }

      Advance(new Build { Column = batch.Key, Entries = batch.Entries, Replaces = true }, ulong.MaxValue);
    }

    /// <summary>
    /// Draws props over the next frames, within the time <see cref="_Process"/> gives them.
    /// </summary>
    /// <param name="replaces">
    /// Whether they are the whole column, which then takes the place of what was drawn for it once it is complete.
    /// Otherwise they are added, each in place of what was drawn for the same entity.
    /// </param>
    public void Draw(ChunkKey column, IReadOnlyList<ChunkStaticEntitiesSMSG.Entry> entries, bool replaces)
    {
      if (replaces)
      {
        DropBuilds(column);
      }

      _builds.Add(new Build
      {
        Column = column, Entries = entries, Replaces = replaces, Resources = Preload(entries)
      });
    }

    /// <summary>Columns, or later slabs of them, that are not on screen yet.</summary>
    public int Backlog => _builds.Count;

    /// <summary>
    /// Whether models are loaded in the background. Not in a headless run: the renderer that stands in there cannot
    /// create a mesh on two threads at once.
    /// </summary>
    private static readonly bool LoadsOnThreads = DisplayServer.GetName() != "headless";

    /// <summary>Has the models of these props loaded in the background, and returns their paths.</summary>
    public HashSet<string> Preload(IReadOnlyList<ChunkStaticEntitiesSMSG.Entry> entries)
    {
      var paths = new HashSet<string>();
      foreach (var entry in entries)
      {
        if (Mesh.StructurePieces.IsPiece(entry.Kind))
        {
          paths.UnionWith(StructurePieceModels.Resources);
          continue;
        }

        var appearance = PropAppearance.Of(entry.Kind);
        if (appearance.HasScene)
        {
          paths.Add(appearance.SceneFor(entry.Variant).Path);
        }

        // Also for a standing tree, whose click target is as wide as its stump.
        if (appearance.HasStumps)
        {
          paths.Add(appearance.StumpFor(entry.Variant).Path);
        }

        if (!appearance.HasScene && appearance.HasMesh)
        {
          paths.Add(appearance.MeshPath);
          if (!string.IsNullOrEmpty(appearance.MaterialPath))
          {
            paths.Add(appearance.MaterialPath);
          }
        }
      }

      foreach (var path in paths)
      {
        if (LoadsOnThreads && !_resources.ContainsKey(path) && !_loading.Contains(path) &&
            ResourceLoader.LoadThreadedRequest(path) == Error.Ok)
        {
          _loading.Add(path);
        }
      }

      return paths;
    }

    public override void _Process(double delta)
    {
      var until = Time.GetTicksUsec() + (_builds.Count > RushAbove ? RushMicros : BuildMicros);

      while (_builds.Count > 0)
      {
        var build = _builds[0];
        if (!IsLoaded(build.Resources) || !Advance(build, until))
        {
          return;
        }

        _builds.Remove(build);
      }
    }

    private bool IsLoaded(HashSet<string> paths)
    {
      foreach (var path in paths)
      {
        if (_loading.Contains(path) &&
            ResourceLoader.LoadThreadedGetStatus(path) == ResourceLoader.ThreadLoadStatus.InProgress)
        {
          return false;
        }
      }

      return true;
    }

    /// <summary>Works on a build until it is complete, which returns true, or the time is up.</summary>
    /// <param name="until">On the clock of <c>Time.GetTicksUsec</c>.</param>
    private bool Advance(Build build, ulong until)
    {
      build.Steps ??= StepsOf(build).GetEnumerator();

      while (build.Steps.MoveNext())
      {
        if (Time.GetTicksUsec() >= until)
        {
          return false;
        }
      }

      if (build.Replaces)
      {
        AnnounceMissing(build);
        RemoveDrawn(build.Column);
        _byChunk[build.Column] = build.Container;
        _drawn[build.Column] = build.Ledger;
        build.Container.Visible = true;
      }

      if (build.HasIndoorProps)
      {
        EmitSignal(SignalName.IndoorPropsDrawn);
      }

      return true;
    }

    /// <summary>Draws a build's props, handing back after each small piece of work.</summary>
    private IEnumerable<bool> StepsOf(Build build)
    {
      OpenContainer(build);

      // Only allocated once this chunk turns out to hold something that is not a tree, which most do.
      Dictionary<int, List<ChunkStaticEntitiesSMSG.Entry>> batched = null;
      List<ChunkStaticEntitiesSMSG.Entry> pieces = null;

      foreach (var batchEntry in build.Entries)
      {
        var entry = batchEntry;
        var appearance = PropAppearance.Of(entry.Kind);
        var stump = entry.Growth == global::Protocol.GrowthStage.Stump;

        if (build.Removed.Contains(entry.EntityId))
        {
          continue;
        }

        if (!build.Replaces)
        {
          Undraw(build.Container, build.Ledger, entry.EntityId);
        }

        if (Mesh.StructurePieces.IsPiece(entry.Kind))
        {
          (pieces ??= new List<ChunkStaticEntitiesSMSG.Entry>()).Add(entry);
          continue;
        }

        if (appearance.HasScene && (!stump || appearance.HasStumps))
        {
          AddSceneProp(build, entry, appearance);
          yield return true;
          continue;
        }

        // A stump arrives with its tree's full height, which on a placeholder box would stand a tree-sized
        // block where the tree was removed.
        if (stump)
        {
          entry = entry with { Height = StumpPlaceholderHeight };
        }

        batched ??= new Dictionary<int, List<ChunkStaticEntitiesSMSG.Entry>>();
        if (!batched.TryGetValue(entry.Kind, out var list))
        {
          list = new List<ChunkStaticEntitiesSMSG.Entry>();
          batched[entry.Kind] = list;
        }
        list.Add(entry);
      }

      if (pieces != null)
      {
        // Held here, so the models find them loaded.
        foreach (var path in StructurePieceModels.Resources)
        {
          ResourceAt<Resource>(path, $"[props] {path} did not load; the building pieces need it.");
        }

        foreach (var step in AddStructurePieces(build.Container, pieces))
        {
          yield return step;
        }
      }

      if (build.Replaces && _roofs.TryGetValue(build.Column, out var roofs))
      {
        AddRoofs(build.Container, roofs);
        yield return true;
      }

      if (batched != null)
      {
        foreach (var (kind, entries) in batched)
        {
          foreach (var step in AddBatch(build, kind, entries))
          {
            yield return step;
          }
        }
      }
    }

    private void OpenContainer(Build build)
    {
      if (!build.Replaces && _byChunk.TryGetValue(build.Column, out var drawn))
      {
        build.Container = drawn;
        build.Ledger = _drawn[build.Column];
        return;
      }

      build.Container = new Node3D
      {
        Name = $"Chunk_{build.Column.X}_{build.Column.Y}", Visible = !build.Replaces
      };
      build.Ledger = new Dictionary<long, Drawn>();
      AddChild(build.Container);

      if (!build.Replaces)
      {
        _byChunk[build.Column] = build.Container;
        _drawn[build.Column] = build.Ledger;
      }
    }

    /// <summary>
    /// Instantiates one visual scene for a prop that has one.
    /// </summary>
    /// <remarks>
    /// Scaled <b>uniformly</b>, as the batched art is and unlike a placeholder box's y-only scaling. A
    /// placeholder is a unit box whose width means nothing, so stretching it vertically is the only sensible
    /// reading of a height; a real model is proportioned, and the generator draws a tree's trunk height and
    /// crown radius off the same roll specifically so that a big tree has a big crown. Scaling one axis would
    /// give a tall tree a sapling's canopy.
    ///
    /// <para>
    /// A stump is the exception. It takes its tree's scale across, so it is as wide as the trunk that stood
    /// there, but its rise is capped: a woodcutter cuts a big tree as low as a small one, and the big trees
    /// are scaled up so far that a uniform scale would leave them a waist-high stump.
    /// </para>
    /// </remarks>
    private void AddSceneProp(
      Build build, ChunkStaticEntitiesSMSG.Entry entry, PropAppearance.Kind appearance)
    {
      var stump = entry.Growth == global::Protocol.GrowthStage.Stump;
      var variant = stump ? appearance.StumpFor(entry.Variant) : appearance.SceneFor(entry.Variant);
      var scene = SceneFor(entry.Kind, variant.Path);
      if (scene == null)
      {
        return;
      }

      var node = scene.Instantiate<Node3D>();
      if (node is IVariantProp marked)
      {
        marked.ShowVariant(entry.Variant);
      }

      var scale = variant.NaturalHeight > 0f ? entry.Height / variant.NaturalHeight : 1f;
      var rise = stump ? Mathf.Min(scale, MaxStumpRise) : scale;
      // In the prop's own frame, as AddBatch explains: a non-uniform world-axis scale would shear it.
      var basis = new Basis(Vector3.Up, entry.Yaw) * Basis.FromScale(new Vector3(scale, rise, scale));

      node.Transform = new Transform3D(basis, GroundedPositionOf(entry));
      build.Container.AddChild(node);
      if (appearance.Indoors || appearance.KeptDry)
      {
        WeatherOverlay.KeepDry(node);
      }
      else
      {
        WeatherOverlay.Register(node, moving: false);
      }

      // A child of the model, so it goes when the model does. The scale is uniform, so the box is sized in the
      // model's own units. A kind that leaves a stump is clicked at its trunk, as wide as that stump and
      // TrunkPickHeight tall: a box the size of the crown claims ground metres away from the tree.
      Area3D picker = null;
      if (!stump && (appearance.Collectible || appearance.Action != PropAppearance.PropAction.None))
      {
        if (appearance.HasStumps)
        {
          var across = TrunkWidthOf(entry.Kind, appearance.StumpFor(entry.Variant), node);
          picker = NewPicker(entry, new Vector2(across, across), TrunkPickHeight / scale, appearance);
        }
        else
        {
          var footprint = FootprintOf(variant.Path, node);
          var size = appearance.StructureHeight > 0f ? footprint : Vector2.One * (WidestOf(footprint) * ScenePickShare);
          picker = NewPicker(entry, size, variant.NaturalHeight, appearance);
        }

        node.AddChild(picker);
        if (appearance.Indoors)
        {
          picker.InputRayPickable = false;
          _indoors.Add((node, picker));
          build.HasIndoorProps = true;
        }
      }

      build.Ledger[entry.EntityId] = new Drawn { Node = node, Picker = picker };
    }

    /// <summary>
    /// Draws a column's building pieces, one multimesh for each model: a node per piece costs about eight times as much,
    /// and a town is thousands of pieces. Nothing here is clicked: a piece is chosen by its cell.
    /// </summary>
    private IEnumerable<bool> AddStructurePieces(
      Node3D container, List<ChunkStaticEntitiesSMSG.Entry> entries)
    {
      var placements = new Dictionary<string, List<(Transform3D Transform, Color Cells, Color Sky)>>();
      void Place(string model, Transform3D transform, Color cells)
      {
        if (!placements.TryGetValue(model, out var list))
        {
          list = new List<(Transform3D, Color, Color)>();
          placements[model] = list;
        }

        list.Add((transform.ScaledLocal(Vector3.One * VoxelSize), cells, PieceSky.Of(Structures, model, transform, VoxelSize)));
      }

      var pieces = new List<PrefabCatalogue.Piece>(entries.Count);
      var loose = new HashSet<PrefabCatalogue.Piece>();
      foreach (var entry in entries)
      {
        // Entry.Position is in Godot's axis order: its z is the server's y.
        var (x, y, z) = (entry.Position.X, entry.Position.Z, entry.Position.Y);
        var piece = new PrefabCatalogue.Piece(entry.Kind, x, y, z, Mesh.StructurePieces.QuarterTurnsOf(entry.Yaw));
        pieces.Add(piece);
        if (!PrefabCatalogue.IsPrefabPiece(entry.EntityId))
        {
          loose.Add(piece);
        }

        var transform = StructurePieceVisual.TransformOf(x, y, z, entry.Yaw, VoxelSize);
        Place(StructurePieceModels.ModelOf(entry.Kind, entry.Variant), transform, CellsOf(piece, transform.Origin));
      }

      foreach (var post in WallPosts.Of(pieces))
      {
        var at = new Vector3(post.At.X, post.At.Z, post.At.Y) * VoxelSize;
        Place(StructurePieceModels.Post, new Transform3D(Basis.Identity, at), CellsOf(post.Wall, at));
      }

      // The way from a model to the cells its piece may belong to, for structure_piece.gdshader: the piece's own, which
      // is inside its building in a prefab, and for a player's wall also the one behind it.
      Color CellsOf(PrefabCatalogue.Piece piece, Vector3 from)
      {
        var own = StructurePieceVisual.TransformOf(piece.X, piece.Y, piece.Z, piece.Turns * Mathf.Pi / 2f, VoxelSize);
        var isWall = piece.Kind is Mesh.StructurePieces.Wall or Mesh.StructurePieces.Doorway;
        var first = own.Origin - from;
        var second = isWall && loose.Contains(piece) ? first + own.Basis.X * VoxelSize : first;

        return new Color(first.X, first.Z, second.X, second.Z);
      }

      foreach (var (model, placed) in placements)
      {
        var multi = new MultiMesh
        {
          TransformFormat = MultiMesh.TransformFormatEnum.Transform3D,
          UseCustomData = true,
          UseColors = true,
          Mesh = StructurePieceModels.MeshOf(model),
          InstanceCount = placed.Count
        };
        for (var i = 0; i < placed.Count; i++)
        {
          multi.SetInstanceTransform(i, placed[i].Transform);
          multi.SetInstanceCustomData(i, placed[i].Cells);
          multi.SetInstanceColor(i, placed[i].Sky);
        }

        container.AddChild(new MultiMeshInstance3D
        {
          Name = $"Pieces_{model}", Multimesh = multi, MaterialOverride = StructurePieceModels.Material
        });

        yield return true;
      }
    }

    /// <summary>
    /// Draws every prop of one kind in this chunk as a single multimesh, plus a click target each if the kind
    /// is collectible.
    /// </summary>
    /// <remarks>
    /// One method for both the real art and the placeholder boxes, because the difference between them is two
    /// lines: which mesh goes in, and whether the transform is scaled proportionally or only vertically.
    ///
    /// <para>
    /// <b>Art scales uniformly</b>, for <see cref="AddSceneProp"/>'s reason - a plant that grew tall grew wide
    /// - and because the wind in <c>grass.gdshader</c> inverts this basis on the assumption that it is a yaw
    /// and a uniform scale, which makes the inverse a transpose rather than a general one.
    /// </para>
    ///
    /// <para>
    /// <b>A placeholder scales on y only</b>: the mesh is a box of the kind's own width, so this makes a tall
    /// thing tall rather than also fat. A building is the exception and is scaled
    /// on all three axes, because its footprint arrives per entry - see
    /// <see cref="ChunkStaticEntitiesSMSG.Entry.HasFootprint"/>. Its x and z factors are <i>relative to the
    /// kind's own placeholder width</i>, since the shared mesh is already that wide; a building whose row said
    /// 5 m and whose lot is 9 m across is scaled by 1.8 rather than by 9. Keeping the shared mesh is what lets
    /// a whole town's houses stay one multimesh instead of one draw each.
    /// </para>
    /// </remarks>
    private IEnumerable<bool> AddBatch(Build build, int kind, List<ChunkStaticEntitiesSMSG.Entry> entries)
    {
      var appearance = PropAppearance.Of(kind);

      // Null when the kind has no art, and also when it named art that would not load - in which case it falls
      // back to the placeholder box rather than to nothing, on the reasoning behind PropAppearance's magenta:
      // a prop that is drawn wrong is a bug report, and one that is not drawn at all is indistinguishable from
      // ground that genuinely has nothing on it.
      var art = appearance.HasMesh ? ArtFor(kind, appearance) : null;

      var multi = new MultiMesh
      {
        TransformFormat = MultiMesh.TransformFormatEnum.Transform3D,
        Mesh = art ?? PlaceholderFor(kind),
        InstanceCount = entries.Count
      };

      // The mesh's own footprint, which is what a pick box is sized against once a kind is drawn as art. Zero
      // for a placeholder, where PlaceholderWidth is the answer instead.
      var footprint = 0f;
      if (art != null)
      {
        var box = art.GetAabb().Size;
        footprint = Mathf.Max(box.X, box.Z);
      }

      // The width the shared placeholder mesh was built at, which every per-entry footprint is expressed
      // against. Guarded because a row with a zero width would otherwise divide by it.
      var meshWidth = Mathf.Max(appearance.PlaceholderWidth, 0.001f);

      for (var i = 0; i < entries.Count; i++)
      {
        var entry = entries[i];

        // Taken away since the slots were counted out.
        if (build.Removed.Contains(entry.EntityId))
        {
          multi.SetInstanceTransform(i, Undrawn);
          continue;
        }

        var position = GroundedPositionOf(entry);

        Basis basis;
        Vector2 pickSize;

        // A placeholder is a BoxMesh, and Godot centres one on its own origin - so drawn at the ground
        // position every one of them stood half underground, which on a three-storey house is four and a half
        // metres of it. Art keeps its own origin, which sits at the base. AddPicker already lifted its box by
        // the same half-height, so the click target was the only part of a placeholder in the right place.
        var lift = 0f;

        if (art != null)
        {
          var scale = appearance.NaturalHeight > 0f ? entry.Height / appearance.NaturalHeight : 1f;
          basis = new Basis(Vector3.Up, entry.Yaw).Scaled(new Vector3(scale, scale, scale));
          pickSize = Vector2.One * footprint * scale;
        }
        else
        {
          // Local x is the facing axis, so half-length scales x and half-width scales z. Doubled because the
          // wire carries half-extents and the mesh is a full width.
          var along = entry.HasFootprint ? entry.HalfLength * 2f / meshWidth : 1f;
          var across = entry.HasFootprint ? entry.HalfWidth * 2f / meshWidth : 1f;

          // Scaled in the prop's own frame, not the world's. <c>Basis.Scaled</c> multiplies rows, which is
          // <c>diag(s) * B</c> - a world-axis scale applied after the yaw - and a non-uniform one of those
          // shears a turned box into a parallelepiped: at 45 deg of yaw a 10.35 x 16.2 m house drew as a 13.6 m
          // rhombus with 115 deg corners, and at 90 deg its length and width swapped outright. Uniform scales
          // commute with rotation, which is why the art path above can keep the shorter spelling.
          basis = new Basis(Vector3.Up, entry.Yaw) * Basis.FromScale(new Vector3(along, entry.Height, across));
          // The whole footprint, so a click anywhere on a building's walls lands.
          pickSize = entry.HasFootprint
            ? new Vector2(entry.HalfLength * 2f, entry.HalfWidth * 2f)
            : Vector2.One * appearance.PlaceholderWidth;
          lift = entry.Height * 0.5f;
        }

        // A building's walls are its prefab's pieces; the box stays in the batch only to keep the slots in step.
        if (appearance.BuiltFromPrefab)
        {
          basis = Basis.FromScale(Vector3.Zero);
        }

        multi.SetInstanceTransform(i, new Transform3D(basis, position + new Vector3(0f, lift, 0f)));

        var picker = appearance.Collectible || appearance.Action != PropAppearance.PropAction.None
          ? AddPicker(build.Container, entry, position, pickSize, appearance)
          : null;

        build.Ledger[entry.EntityId] = new Drawn { Node = picker, Batch = multi, Slot = i, Picker = picker };

        yield return true;
      }

      var node = new MultiMeshInstance3D { Multimesh = multi };
      var swaysInWind = false;

      if (art != null)
      {
        var material = MaterialFor(kind, appearance);
        if (material != null)
        {
          node.MaterialOverride = material;
          swaysInWind = true;
        }

        // The wind in grass.gdshader moves vertices that Godot's own bounds know nothing about, so a leaning
        // tuft at the edge of the frustum would be culled with its blades still on screen. A flat margin
        // rather than a computed AABB because the displacement has a hard ceiling: `wind_max_lean` times the
        // tallest thing drawn this way, which is a reed at about 2.3 m.
        node.ExtraCullMargin = WindReach;
      }
      else
      {
        PropMaterial.Colour(node, appearance.PlaceholderColour);
      }

      build.Container.AddChild(node);

      // An overlay cannot follow vertices its own shader does not move, so the swaying kinds read the weather
      // in grass.gdshader instead.
      if (!swaysInWind)
      {
        WeatherOverlay.Register(node, moving: false);
      }
    }

    /// <summary>
    /// Gives one prop a click target: an <see cref="Area3D"/> standing where it does, carrying its id.
    /// </summary>
    /// <remarks>
    /// The pick box is at least <see cref="MinPickWidth"/> across, because a 0.3 m shard at any distance is
    /// otherwise a target nobody can hit. It is deliberately not the server's <c>collider</c> block from
    /// <c>prop-kinds.yml</c>: that one is for movement, which wants the real extent, and this one is for
    /// clicking, which wants a generous one.
    ///
    /// <para>
    /// For a kind with art the width is the <i>drawn</i> footprint, which for a clump of grass is a couple of
    /// metres and far wider than the row's <c>PlaceholderWidth</c>. That is the point: what the player is
    /// aiming at is the blades they can see, and a 0.6 m box in the middle of a 2.3 m clump would refuse
    /// clicks that visibly landed on the plant.
    /// </para>
    ///
    /// <para>
    /// <paramref name="size"/> is along and across the prop's yaw, the same frame its mesh is scaled in.
    /// </para>
    /// </remarks>
    private Area3D AddPicker(
      Node3D container, ChunkStaticEntitiesSMSG.Entry entry, Vector3 position, Vector2 size,
      PropAppearance.Kind appearance)
    {
      var area = NewPicker(entry, size, entry.Height, appearance);
      area.Transform = new Transform3D(new Basis(Vector3.Up, entry.Yaw), position);
      container.AddChild(area);

      return area;
    }

    /// <summary>A prop's click target, standing at its own origin and not yet in the tree.</summary>
    /// <param name="height">How tall the box is, in the units of whatever it is added to.</param>
    private Area3D NewPicker(
      ChunkStaticEntitiesSMSG.Entry entry, Vector2 size, float height, PropAppearance.Kind appearance)
    {
      // Picked by the mouse ray only, which reads the layer. Monitoring would have the physics step test every
      // picker against the terrain under it for overlaps nothing listens to - the entity visuals switch it off too.
      var area = new Area3D
      {
        Name = $"prop {entry.EntityId}",
        Monitoring = false,
        CollisionMask = 0
      };

      // Before AddChild, so the script is attached by the time the node enters the tree - the same ordering
      // TerrainRenderer.NewBody documents.
      area.SetScript(PropPicker);

      area.AddChild(new CollisionShape3D
      {
        Shape = new BoxShape3D
        {
          Size = new Vector3(Mathf.Max(size.X, MinPickWidth), height, Mathf.Max(size.Y, MinPickWidth))
        },
        // The prop grows upward from its own origin, so the box's centre sits at half its height.
        Position = new Vector3(0f, height * 0.5f, 0f)
      });

      area.Set("entity_id", entry.EntityId);
      area.Set("kind", entry.Kind);
      area.Set("collectible", appearance.Collectible);
      area.Set("action", PropAppearance.ActionName(appearance.Action));
      area.Set("yield_item_id", appearance.YieldItemId);
      area.Set("name_key", appearance.NameKey ?? "");
      area.Set("needs", PropAppearance.NeedName(appearance.Needs));
      area.Set("height_metres", entry.Height);
      area.Set("is_built", appearance.StructureHeight > 0f);
      area.Set("debris", PropAppearance.DebrisName(appearance.Debris));
      area.Set("debris_colour", appearance.PlaceholderColour);
      area.Set("nearest_wall_tiles", entry.HasFootprint ? Mathf.Min(entry.HalfLength, entry.HalfWidth) : 0f);

      // Physics picking is a signal on the collision object, and a node built in code has to wire it itself.
      // Enter and exit as well as the click, because the cursor has to name what a click here would do before
      // the player commits to one - see MouseStateDefault.
      area.Connect(CollisionObject3D.SignalName.InputEvent, new Callable(area, "_on_input_event"));
      area.Connect(CollisionObject3D.SignalName.MouseEntered, new Callable(area, "_on_mouse_entered"));
      area.Connect(CollisionObject3D.SignalName.MouseExited, new Callable(area, "_on_mouse_exited"));

      return area;
    }

    /// <summary>
    /// How wide and deep a scene's meshes stand, in its own units, measured once per model off its first instance.
    /// </summary>
    private Vector2 FootprintOf(string path, Node3D instance)
    {
      if (_sceneFootprints.TryGetValue(path, out var known))
      {
        return known;
      }

      var bounds = new Aabb();
      var found = false;
      foreach (var mesh in instance.FindChildren("*", nameof(MeshInstance3D), true, false))
      {
        var drawn = (MeshInstance3D)mesh;
        // In the scene root's frame, without the prop's own yaw and scale.
        var toRoot = instance.GlobalTransform.AffineInverse() * drawn.GlobalTransform;
        var box = toRoot * drawn.GetAabb();
        bounds = found ? bounds.Merge(box) : box;
        found = true;
      }

      var footprint = found ? new Vector2(bounds.Size.X, bounds.Size.Z) : new Vector2(MinPickWidth, MinPickWidth);
      _sceneFootprints[path] = footprint;
      return footprint;
    }

    private static float WidestOf(Vector2 footprint) => Mathf.Max(footprint.X, footprint.Y);

    /// <summary>
    /// How wide the stump a prop leaves stands, in its own units, which is how wide its trunk is.
    /// </summary>
    /// <param name="host">A prop in the tree, to hang the stump off while it is measured.</param>
    private float TrunkWidthOf(int kind, PropAppearance.SceneVariant stump, Node3D host)
    {
      if (_sceneFootprints.TryGetValue(stump.Path, out var known))
      {
        return WidestOf(known);
      }

      var scene = SceneFor(kind, stump.Path);
      if (scene == null)
      {
        return MinPickWidth;
      }

      var instance = scene.Instantiate<Node3D>();
      host.AddChild(instance);
      var width = WidestOf(FootprintOf(stump.Path, instance));
      host.RemoveChild(instance);
      instance.QueueFree();
      return width;
    }

    /// <summary>
    /// Un-draws one prop, leaving the rest of its chunk alone.
    /// </summary>
    /// <remarks>
    /// Surgical rather than re-running <see cref="Apply"/> for the chunk, because <see cref="Apply"/> replaces
    /// the whole container: collecting one herb would free and re-instantiate every tree model in the
    /// column, which is a visible hitch for a change to a single prop.
    ///
    /// <para>
    /// Idempotent, which matters more than it looks. A prop that was promoted before being collected carries a
    /// <c>Dirtyable</c> <c>Health</c>, so its destruction also emits the ordinary entity vanish alongside our
    /// map-channel removal - and a chunk that unloads between the two calls has already taken the node.
    /// </para>
    /// </remarks>
    /// <returns>true if something was actually taken away</returns>
    public bool RemoveEntity(ChunkKey key, long entityId)
    {
      if (_drawn.TryGetValue(key, out var byId) && byId.TryGetValue(entityId, out var drawn))
      {
        Announce(entityId, drawn, isNamed: true);
      }

      var removed = byId != null && Undraw(_byChunk[key], byId, entityId);

      foreach (var build in _builds)
      {
        if (!build.Column.Equals(key))
        {
          continue;
        }

        build.Removed.Add(entityId);
        removed |= build.Ledger != null && Undraw(build.Container, build.Ledger, entityId);
      }

      return removed;
    }

    /// <summary>Announces what is drawn for a column and is not in the build that takes its place.</summary>
    private void AnnounceMissing(Build build)
    {
      if (!_drawn.TryGetValue(build.Column, out var before))
      {
        return;
      }

      foreach (var (entityId, drawn) in before)
      {
        if (!build.Ledger.ContainsKey(entityId))
        {
          Announce(entityId, drawn, isNamed: false);
        }
      }
    }

    private void Announce(long entityId, Drawn drawn, bool isNamed)
    {
      if (drawn.Picker == null || !IsInstanceValid(drawn.Picker))
      {
        return;
      }

      EmitSignal(SignalName.PropGone, entityId, drawn.Picker, drawn.Batch == null ? drawn.Node : null, isNamed);
    }

    /// <summary>Where a batch slot is parked that draws nothing.</summary>
    private static readonly Transform3D Undrawn =
      new(new Basis(Vector3.Zero, Vector3.Zero, Vector3.Zero), Vector3.Zero);

    private static bool Undraw(Node3D container, Dictionary<long, Drawn> ledger, long entityId)
    {
      if (!ledger.Remove(entityId, out var drawn))
      {
        return false;
      }

      // A MultiMesh can only truncate its tail, so an arbitrary instance goes away by being parked at a zero
      // basis: every triangle collapses to a point and the rasteriser drops it. The slot is not reused - the
      // next batch for this chunk rebuilds the whole buffer anyway.
      if (drawn.Batch != null && IsInstanceValid(drawn.Batch))
      {
        drawn.Batch.SetInstanceTransform(drawn.Slot, Undrawn);
      }

      // Elsewhere if a listener of PropGone took it.
      if (drawn.Node != null && IsInstanceValid(drawn.Node) && drawn.Node.GetParent() == container)
      {
        drawn.Node.QueueFree();
      }

      return true;
    }

    /// <summary>
    /// Where a prop drawn with a node of its own stands - a scene, or the click target of a clickable prop.
    /// Null once it is gone, or when it was only ever a slot in a batch.
    /// </summary>
    public Variant PositionOf(long entityId)
    {
      var node = NodeOf(entityId);
      return node != null ? node.GlobalPosition : default(Variant);
    }

    /// <summary>The node <see cref="PositionOf"/> finds, or null.</summary>
    public Node3D NodeOf(long entityId) =>
      TryFind(entityId, out var drawn) && IsInstanceValid(drawn.Node) ? drawn.Node : null;

    /// <summary>The click target of a clickable prop, or null once it is gone.</summary>
    public Area3D PickerOf(long entityId) =>
      TryFind(entityId, out var drawn) && IsInstanceValid(drawn.Picker) ? drawn.Picker : null;

    /// <summary>The scene a prop is drawn as, or null if it is a slot in a batch or gone.</summary>
    public Node3D ModelOf(long entityId) =>
      TryFind(entityId, out var drawn) && drawn.Batch == null && IsInstanceValid(drawn.Node) ? drawn.Node : null;

    private bool TryFind(long entityId, out Drawn drawn)
    {
      foreach (var byId in _drawn.Values)
      {
        if (byId.TryGetValue(entityId, out drawn))
        {
          return true;
        }
      }

      drawn = default;
      return false;
    }

    /// <summary>Drops everything drawn for a chunk. Safe to call for a chunk that was never drawn.</summary>
    public void Remove(ChunkKey key)
    {
      DropBuilds(key);
      RemoveDrawn(key);
    }

    /// <summary>Forgets what a column was still to be given.</summary>
    private void DropBuilds(ChunkKey column)
    {
      _builds.RemoveAll(build =>
      {
        if (!build.Column.Equals(column))
        {
          return false;
        }

        if (build.Replaces)
        {
          build.Container?.QueueFree();
        }

        return true;
      });
    }

    private void RemoveDrawn(ChunkKey key)
    {
      // Dropped wholesale rather than per prop: the container's own QueueFree below already takes the scene
      // instances, the multimeshes and the pickers with it, so this is only the ledger catching up.
      _drawn.Remove(key);

      if (!_byChunk.Remove(key, out var container))
      {
        return;
      }

      if (IsInstanceValid(container))
      {
        container.QueueFree();
      }
    }

    public void Clear()
    {
      foreach (var build in new List<Build>(_builds))
      {
        DropBuilds(build.Column);
      }

      foreach (var key in new List<ChunkKey>(_byChunk.Keys))
      {
        Remove(key);
      }

      _roofs.Clear();
    }

    /// <summary>
    /// The pitched roofs drawn over a column's prefab buildings the next time it is applied, or none. Set by
    /// <see cref="ChunkStreamManager"/> just before it applies the column, which is when they can change.
    /// </summary>
    public void SetRoofs(ChunkKey column, List<PitchedRoof.Spec> roofs)
    {
      if (roofs == null || roofs.Count == 0)
      {
        _roofs.Remove(column);
        return;
      }

      _roofs[column] = roofs;
    }

    /// <summary><c>ROOF</c> of <c>prop.gdshaderinc</c>, in place of the quarter of a piece.</summary>
    private const float RoofFlag = PieceSky.Quarters;

    /// <summary>
    /// Draws a column's pitched roofs as one mesh, in the pieces' material so the cut-away opens them too.
    /// </summary>
    private static void AddRoofs(Node3D container, List<PitchedRoof.Spec> roofs)
    {
      var tool = new SurfaceTool();
      tool.Begin(Godot.Mesh.PrimitiveType.Triangles);
      tool.SetCustomFormat(0, SurfaceTool.CustomFormat.RgFloat);

      foreach (var roof in roofs)
      {
        // The middle of a cell, so that it is well inside the building.
        var middleX = Mathf.Floor(roof.MinX + roof.SizeX / 2f) + 0.5f;
        var middleZ = Mathf.Floor(roof.MinZ + roof.SizeZ / 2f) + 0.5f;
        tool.SetCustom(0, new Color(middleX, middleZ, 0f) * VoxelSize);
        foreach (var face in RoofShell.Of(roof))
        {
          tool.SetNormal(face.Normal);
          tool.SetUV2(new Vector2(face.Layer, RoofFlag));
          foreach (var triangle in RoofShell.TrianglesOf(face))
          {
            foreach (var corner in triangle)
            {
              tool.SetUV(corner.Uv);
              tool.AddVertex(corner.At * VoxelSize);
            }
          }
        }
      }

      tool.GenerateTangents();
      container.AddChild(new MeshInstance3D
      {
        Name = "Roofs", Mesh = tool.Commit(), MaterialOverride = StructurePieceModels.Material
      });
    }

    /// <summary>
    /// What <paramref name="path"/> holds, loaded once: collected from the loader threads if <see cref="Preload"/>
    /// asked for it, and loaded here and now if not.
    /// </summary>
    /// <param name="onFailure">What to say on the log if it will not load. Said once.</param>
    /// <remarks>
    /// A failed load is cached as null too. Retrying it per prop would put a file-not-found error on the log
    /// for every tree in the view rather than once for the model.
    /// </remarks>
    private T ResourceAt<T>(string path, string onFailure) where T : Resource
    {
      if (!_resources.TryGetValue(path, out var resource))
      {
        resource = _loading.Remove(path) ? ResourceLoader.LoadThreadedGet(path) : ResourceLoader.Load(path);
        if (resource is not T)
        {
          GD.PushError(onFailure);
        }

        _resources[path] = resource;
      }

      return resource as T;
    }

    /// <summary>One of a kind's visual scenes, or null if it could not be loaded.</summary>
    private PackedScene SceneFor(int kind, string path) => ResourceAt<PackedScene>(
      path, $"[props] kind {kind} names {path}, which did not load; the props given it will not be drawn.");

    /// <summary>The batched art mesh for a kind, loaded once, or null if it could not be loaded.</summary>
    /// <remarks>
    /// Six kinds name two meshes between them, which are held once.
    /// </remarks>
    private Godot.Mesh ArtFor(int kind, PropAppearance.Kind appearance) => ResourceAt<Godot.Mesh>(
      appearance.MeshPath,
      $"[props] kind {kind} names {appearance.MeshPath}, which did not load; it falls back to a box.");

    /// <summary>
    /// The material a kind's art is drawn with, built once, or null to keep the mesh's own.
    /// </summary>
    /// <remarks>
    /// Duplicated per kind rather than shared, so that a blighted twin can differ from its healthy one by two
    /// colours without a second material file. A shallow duplicate: the noise texture behind the albedo is a
    /// sub-resource and stays shared between all six.
    /// </remarks>
    private Material MaterialFor(int kind, PropAppearance.Kind appearance)
    {
      if (_materials.TryGetValue(kind, out var cached))
      {
        return cached;
      }

      Material material = null;

      if (!string.IsNullOrEmpty(appearance.MaterialPath))
      {
        var template = ResourceAt<ShaderMaterial>(
          appearance.MaterialPath,
          $"[props] kind {kind} names {appearance.MaterialPath}, which did not load; " +
          "it falls back to the mesh's own material.");

        if (template != null)
        {
          var own = (ShaderMaterial)template.Duplicate();
          own.SetShaderParameter(UvVAtTip, appearance.UvVAtTip);

          if (appearance.BladeTip.HasValue)
          {
            own.SetShaderParameter(BladeTip, appearance.BladeTip.Value);
          }

          if (appearance.BladeBase.HasValue)
          {
            own.SetShaderParameter(BladeBase, appearance.BladeBase.Value);
          }

          material = own;
        }
      }

      _materials[kind] = material;
      return material;
    }

    /// <summary>A placeholder mesh for a kind with no art, built once.</summary>
    /// <remarks>
    /// Unit height, because <see cref="AddBatch"/> scales a placeholder by the prop's own height.
    /// </remarks>
    private Godot.Mesh PlaceholderFor(int kind)
    {
      if (_placeholders.TryGetValue(kind, out var cached))
      {
        return cached;
      }

      var appearance = PropAppearance.Of(kind);
      Godot.Mesh mesh = new BoxMesh
      {
        Size = new Vector3(appearance.PlaceholderWidth, 1f, appearance.PlaceholderWidth),
        Material = PropMaterial.Plain
      };

      _placeholders[kind] = mesh;
      return mesh;
    }

    /// <summary>
    /// Floor on a pick box's width, in metres, so the smallest props stay clickable.
    /// </summary>
    /// <remarks>
    /// A small mana crystal is drawn 0.3 m across. At the camera's usual distance that is a few pixels, and a
    /// target you have to aim at is worse than one that is slightly bigger than it looks. Nothing is lost by
    /// being generous: overlapping pick boxes still resolve to the nearest, and the server checks range anyway.
    /// </remarks>
    private const float MinPickWidth = 0.6f;

    /// <summary>
    /// How much of a model's width its pick box takes. Not all of it: a crown's rim is thin leaves over the ground,
    /// and a click there is more often meant for the ground or the tree beside it. A structure takes all of its own.
    /// </summary>
    private const float ScenePickShare = 0.6f;

    /// <summary>How tall, in metres, the click box at a tree's trunk is.</summary>
    private const float TrunkPickHeight = 2.5f;

    /// <summary>
    /// How far, in metres, the wind can carry a blade outside the bounds Godot culls its batch against.
    /// </summary>
    /// <remarks>
    /// <c>grass.gdshader</c>'s <c>wind_max_lean</c> is 0.45 of a plant's height at the tip, and the tallest
    /// thing drawn this way is a reed at the top of its spread, about 2.3 m. Rounded up, and generous on
    /// purpose: the cost of an over-large margin is a batch drawn a frame after it could have been culled,
    /// and the cost of a short one is grass vanishing at the edge of the screen in a gale.
    /// </remarks>
    private const float WindReach = 1.2f;
  }
}
