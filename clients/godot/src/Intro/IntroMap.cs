using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Protocol;
using L = BestiaBehemothClient.Intro.IntroLayout;
using Structured = BestiaBehemothClient.Bnet.Message.Map.ChunkStructuresSMSG;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The intro's terrain and props, built from <see cref="IntroLayout"/>: open ground at one height, and cliffs that
  /// rise with the distance from it, too steep to climb.
  /// </summary>
  /// <remarks>
  /// 8 × 8 chunks. Tiles are voxel columns of one metre; heights are in voxels above sea level.
  /// </remarks>
  public sealed class IntroMap
  {
    public const int ChunksAcross = 8;

    /// <summary>The smallest view that takes in the whole map from its middle.</summary>
    public const int ViewRadiusChunks = ChunksAcross / 2;
    public const int TilesAcross = ChunksAcross * WorldLayout.ChunkSize;

    /// <summary>The surface of all open ground. The top voxel is the one below it.</summary>
    public const int GroundZ = 20;

    public static readonly ChunkWrap Wrap = new(32, 32, true, true);

    private const byte Water = 1;
    private const byte Granite = 4;
    private const byte Stone = 7;
    private const byte Gravel = 9;
    private const byte Dirt = 11;
    private const byte Mud = 12;
    private const byte Grass = 13;
    private const byte Cobblestone = 20;
    private const byte PackedEarth = 63;

    private const int SoilDepth = 3;

    /// <summary>Granite above this, stone below: bands that read as strata on the cliffs.</summary>
    private const double GraniteFromZ = GroundZ + 18;

    /// <summary>
    /// The first ring of cliff stands this far above the ground. Over twice <c>WalkRules.MaxStep</c>, so no step
    /// off open ground is ever allowed, whatever the noise adds.
    /// </summary>
    private const double FootRise = 4.0;

    private const double RisePerTile = 1.8;

    /// <summary>Rows of scree along the cliff's foot.</summary>
    private const int ScreeRows = 2;

    /// <summary>How far the scree's outer row stands above the ground, at its lowest.</summary>
    private const double ScreeRise = 1.8;

    /// <summary>How much higher each row of scree stands than the one in front of it.</summary>
    private const double ScreeRisePerRow = 0.8;
    private const double PeakNoise = 13.0;

    private const int DeepWaterBedZ = GroundZ - 4;
    private const int ShallowWaterBedZ = GroundZ - 1;
    private const int StreamBedZ = GroundZ - 3;

    /// <summary>Water stands half a voxel below the ground around it.</summary>
    private const byte WaterTopFill = 128;

    private const double TrailHalfWidth = 1.5;

    /// <summary>Rows of patchy grass between the mud or scree rim and the full meadow.</summary>
    private const int EdgeRows = 2;

    public ClientChunkStore Terrain { get; }

    /// <summary>The house's walls and roof, which the walk rules step against as the client's do.</summary>
    public StructureCells Structures { get; } = new();

    public bool HouseDoorIsOpen { get; private set; }

    /// <summary>
    /// The gates whose walls still stand. The walls are only sent to the client, for its walk prediction: the zone stops
    /// the master by the story's own rule (<see cref="IntroStory.ClosedGateAt"/>), which also notices the try, so the
    /// master can think why the way is closed.
    /// </summary>
    private readonly HashSet<IntroGate> _closedGates = new(IntroStory.Gates);

    public IReadOnlyList<ChunkKey> Keys => _keys;

    private readonly List<ChunkKey> _keys;
    private readonly Dictionary<ChunkKey, ChunkStaticEntitiesSMSG> _props;

    private readonly PrefabCatalogue _prefabs;

    private IntroMap(
      PrefabCatalogue prefabs, ClientChunkStore terrain, List<ChunkKey> keys, Dictionary<ChunkKey, ChunkStaticEntitiesSMSG> props)
    {
      _prefabs = prefabs;
      Terrain = terrain;
      _keys = keys;
      _props = props;
      LayHouse();
    }

    /// <summary>
    /// The same valley as built: shares the terrain, which never changes and is slow to make, and copies the house and
    /// the props, which change as the player fells trees and opens the door.
    /// </summary>
    public IntroMap Fork() => new(_prefabs, Terrain, _keys, _props.ToDictionary(column => column.Key, column => column.Value.Clone()));

    /// <summary>The tree a hint points at: in the forest, the one nearest the path into it.</summary>
    public ulong HintTreeId => _props.Values
      .SelectMany(batch => batch.Entries.Select(entry => (batch.Pos, entry)))
      .Where(prop => prop.entry.Kind == IntroProps.TreeKind && L.Forest.Contains(TileOf(prop.Pos, prop.entry).X, TileOf(prop.Pos, prop.entry).Y))
      .OrderBy(prop => DistanceToForestPath(TileOf(prop.Pos, prop.entry)))
      .First().entry.EntityId;

    /// <summary>A tree that still stands, and the tile it stands on.</summary>
    public bool TryFindStandingTree(ulong id, out (long X, long Y) tile)
    {
      foreach (var batch in _props.Values)
      foreach (var entry in batch.Entries)
      {
        if (entry.EntityId == id && entry.Kind == IntroProps.TreeKind && entry.Growth == GrowthStage.Grown)
        {
          tile = TileOf(batch.Pos, entry);
          return true;
        }
      }

      tile = default;
      return false;
    }

    /// <summary>Leaves a stump where the tree stood, under a new id as the zone gives it; the column to send again.</summary>
    public ChunkStaticEntitiesSMSG FellTree(ulong treeId, ulong stumpId)
    {
      var batch = _props.Values.First(b => b.Entries.Any(e => e.EntityId == treeId));
      var tree = batch.Entries.First(e => e.EntityId == treeId);
      var stump = tree.Clone();
      stump.EntityId = stumpId;
      stump.Growth = GrowthStage.Stump;

      batch.Entries[batch.Entries.IndexOf(tree)] = stump;
      return batch;
    }

    private static (long X, long Y) TileOf(ChunkPos column, ChunkStaticEntitiesSMSG.Types.Entry entry) =>
      (column.X * WorldLayout.ChunkSize + entry.LocalX, column.Y * WorldLayout.ChunkSize + entry.LocalY);

    private static double DistanceToForestPath((long X, long Y) tile) =>
      Math.Abs(tile.X - L.Forest.Right) + Math.Abs(tile.Y - L.WestPath.CentreY);

    public static IntroMap Build(PrefabCatalogue prefabs)
    {
      var map = new IntroMap(
        prefabs, new ClientChunkStore(), new List<ChunkKey>(), new Dictionary<ChunkKey, ChunkStaticEntitiesSMSG>());
      var distances = new Distances(
        FromOpen: TilesFrom(L.IsOpen),
        FromCliff: TilesFrom((x, y) => !L.IsOpen(x, y) && !IsWater(x, y)),
        FromWater: TilesFrom(IsWater));

      for (var chunkY = 0; chunkY < ChunksAcross; chunkY++)
      for (var chunkX = 0; chunkX < ChunksAcross; chunkX++)
      {
        var key = new ChunkKey(chunkX, chunkY, 0);
        map._keys.Add(key);
        map.Terrain.Put(key, BuildChunk(chunkX, chunkY, distances), 0);
      }

      foreach (var (key, entry) in IntroProps.All(GroundZ))
      {
        if (!map._props.TryGetValue(key, out var batch))
        {
          batch = new ChunkStaticEntitiesSMSG { Pos = new ChunkPos { X = key.X, Y = key.Y, Z = key.Z } };
          map._props[key] = batch;
        }

        batch.Entries.Add(entry);
      }

      return map;
    }

    public VoxelChunk ChunkAt(ChunkKey key) => Terrain.Get(key);

    /// <summary>What is built in a column as it stands now, or null if nothing is.</summary>
    public ChunkStructuresSMSG StructuresIn(ChunkKey column)
    {
      var batch = column.Equals(IntroHouse.Column)
        ? IntroHouse.Structures(GroundZ, HouseDoorIsOpen)
        : new ChunkStructuresSMSG { Pos = PosOf(column) };
      batch.Pieces.Add(ClosedGateWalls().Where(wall => wall.Column.Equals(column)).Select(wall => wall.Piece));

      return batch.Pieces.Count > 0 || batch.Prefabs.Count > 0 ? batch : null;
    }

    public void OpenHouseDoor()
    {
      HouseDoorIsOpen = true;
      LayHouse();
    }

    private void LayHouse()
    {
      var house = IntroHouse.Structures(GroundZ, HouseDoorIsOpen);
      var pieces = house.Pieces.Select(piece => Structured.EntryOf(house.Pos, piece));
      var walls = house.Prefabs.Select(Structured.PlacementOf).SelectMany(placement =>
        _prefabs.TryGet(placement.PrefabId, out var prefab)
          ? PrefabCatalogue.EntriesOf(prefab, placement)
          : throw new InvalidOperationException($"no prefab {placement.PrefabId} to build the home from"));
      Structures.ReplaceColumn(IntroHouse.Column, walls.Concat(pieces));
    }

    /// <summary>Takes down the wall across a gate: one change for each column it stood in.</summary>
    public List<StructureDeltaSMSG> OpenGate(IntroGate gate)
    {
      if (!_closedGates.Remove(gate))
      {
        return new List<StructureDeltaSMSG>();
      }

      return IntroGateWalls.Of(gate, GroundZ)
        .GroupBy(wall => wall.Column)
        .Select(column =>
        {
          var delta = new StructureDeltaSMSG { Pos = PosOf(column.Key) };
          delta.Removed.Add(column.Select(wall => wall.Piece.PieceId));
          return delta;
        })
        .ToList();
    }

    private IEnumerable<IntroGateWalls.Placed> ClosedGateWalls() =>
      _closedGates.SelectMany(gate => IntroGateWalls.Of(gate, GroundZ));

    private static ChunkPos PosOf(ChunkKey key) => new() { X = key.X, Y = key.Y, Z = key.Z };

    /// <summary>The trees and rocks standing in a chunk's column, or null if there are none.</summary>
    public ChunkStaticEntitiesSMSG PropsIn(ChunkKey key) => _props.GetValueOrDefault(key);

    /// <summary>The one rule for walking here: the server's step rule, and nothing standing in the way.</summary>
    public bool CanStep(long fromX, long fromY, double fromZ, long toX, long toY, out double landing)
    {
      landing = double.NaN;
      if (L.IsBlocked(toX, toY))
      {
        return false;
      }

      var step = WalkRules.Check(Terrain, Wrap, WorldLayout.ChunkSize, WorldLayout.ChunkHeight,
        fromX, fromY, fromZ, toX, toY, out landing, Structures);
      return step == WalkRules.Step.Allowed;
    }

    /// <summary>How many tiles each tile lies from the nearest open ground, cliff and water; 0 on that ground itself.</summary>
    private readonly record struct Distances(int[,] FromOpen, int[,] FromCliff, int[,] FromWater);

    private static bool IsWater(long x, long y) => L.IsInPond(x, y) || L.IsInStream(x, y);

    /// <summary>How many tiles, diagonals counted as one, each tile lies from the nearest one that is <paramref name="source"/>.</summary>
    private static int[,] TilesFrom(Func<long, long, bool> source)
    {
      var distance = new int[TilesAcross, TilesAcross];
      var open = new Queue<(int X, int Y)>();

      for (var y = 0; y < TilesAcross; y++)
      for (var x = 0; x < TilesAcross; x++)
      {
        distance[x, y] = source(x, y) ? 0 : int.MaxValue;
        if (distance[x, y] == 0)
        {
          open.Enqueue((x, y));
        }
      }

      while (open.Count > 0)
      {
        var (x, y) = open.Dequeue();
        for (var dy = -1; dy <= 1; dy++)
        for (var dx = -1; dx <= 1; dx++)
        {
          var (nx, ny) = (x + dx, y + dy);
          if (nx < 0 || ny < 0 || nx >= TilesAcross || ny >= TilesAcross || distance[nx, ny] != int.MaxValue)
          {
            continue;
          }

          distance[nx, ny] = distance[x, y] + 1;
          open.Enqueue((nx, ny));
        }
      }

      return distance;
    }

    private static VoxelChunk BuildChunk(int chunkX, int chunkY, Distances distances)
    {
      const int size = WorldLayout.ChunkSize;
      const int height = WorldLayout.ChunkHeight;

      var chunk = new VoxelChunk(chunkX, chunkY, 0, size, height, new byte[size * size * height],
        new byte[size * size * height]);

      for (var localY = 0; localY < size; localY++)
      for (var localX = 0; localX < size; localX++)
      {
        var column = new Column(chunk, localX, localY);
        var (tileX, tileY) = (chunkX * size + localX, chunkY * size + localY);

        if (L.IsInPond(tileX, tileY))
        {
          var deep = L.IsInPond(tileX + 1, tileY) && L.IsInPond(tileX - 1, tileY) &&
                     L.IsInPond(tileX, tileY + 1) && L.IsInPond(tileX, tileY - 1);
          column.FillWater(deep ? DeepWaterBedZ : ShallowWaterBedZ);
        }
        else if (L.IsInStream(tileX, tileY))
        {
          column.FillWater(StreamBedZ);
        }
        else if (L.IsOpen(tileX, tileY) && distances.FromCliff[tileX, tileY] <= ScreeRows && !L.IsInCanyon(tileX, tileY))
        {
          column.Fill(ScreeSurface(tileX, tileY, distances.FromCliff[tileX, tileY]), Gravel, Gravel);
        }
        else if (L.IsOpen(tileX, tileY))
        {
          var (top, under) = GroundMaterials(tileX, tileY, distances.FromCliff[tileX, tileY], distances.FromWater[tileX, tileY]);
          column.Fill(GroundZ, top, under);
        }
        else
        {
          var surface = CliffSurface(tileX, tileY, distances.FromOpen[tileX, tileY]);
          var rock = surface >= GraniteFromZ ? Granite : Stone;
          column.Fill(surface, rock, rock);
        }
      }

      return chunk;
    }

    private static (byte Top, byte Under) GroundMaterials(int tileX, int tileY, int fromCliff, int fromWater)
    {
      var fromCircle = L.DistanceToCircleCentre(tileX, tileY);
      var circleEdge = L.CircleRadius + 2.5 * (2.0 * ValueNoise(tileX / 4.0, tileY / 4.0) - 1.0);
      if (fromCircle <= circleEdge)
      {
        return (Cobblestone, Stone);
      }

      // Bare earth under the house, or the grass that grows on grass blocks would stand through its floor.
      if (L.Field.Contains(tileX, tileY) || IntroHouse.Footprint.Contains(tileX, tileY))
      {
        return (Dirt, Dirt);
      }

      if (IsOnTrail(tileX, tileY))
      {
        return (PackedEarth, Dirt);
      }

      // A rim of mud along the water, so no grass stands at the waterline. Then a few rows of patchy grass, from the
      // water and from the scree at the cliff's foot: grass at the edge of bare ground grows short and sparse
      // (TerrainGrass), so the meadow rises to full height over them rather than at one line.
      if (fromWater <= 1)
      {
        return (Mud, Dirt);
      }

      var fromEdge = Math.Min(fromWater, fromCliff);
      if (fromEdge <= EdgeRows + 1)
      {
        var grassShare = (fromEdge - 1.0) / (EdgeRows + 1.0);
        return (ValueNoise(tileX / 1.6 + 41.0, tileY / 1.6) < grassShare ? Grass : Dirt, Dirt);
      }

      return (Grass, Dirt);
    }

    /// <summary>
    /// A trodden trail along the middle of both paths: from the stone circle to the forest, and from the forest through
    /// the home, round to the south of the house and up to its door.
    /// </summary>
    private static bool IsOnTrail(int tileX, int tileY)
    {
      var trailX = L.NorthPath.CentreX + 0.5 + Wobble(tileY / 7.0);
      // It ends where it meets the west trail, so no stub runs on past the junction into the cliff.
      var northEnd = L.CircleCentreY + L.CircleRadius;
      if (tileY >= northEnd && tileY <= WestTrailY(tileX) && Math.Abs(tileX - trailX) <= TrailHalfWidth)
      {
        return true;
      }

      if (tileX < L.Forest.CentreX || tileX > IntroHouse.DoorX + 2)
      {
        return false;
      }

      var trailY = WestTrailY(tileX);
      if (Math.Abs(tileY - trailY) <= TrailHalfWidth)
      {
        return true;
      }

      return tileX >= IntroHouse.DoorX - 1 && tileY > IntroHouse.Room.Bottom && tileY < trailY;
    }

    /// <summary>
    /// The west trail's middle row: wandering along the path, then bending south through the home to run below the
    /// house, a few rows from its door.
    /// </summary>
    private static double WestTrailY(int tileX)
    {
      var wandering = L.WestPath.CentreY + 0.5 + Wobble(tileX / 7.0 + 31.0);
      var bendFromX = L.WestPath.Right;
      var bendToX = IntroHouse.Room.Left - 4;
      var bent = SmoothStep(Math.Clamp((tileX - bendFromX) / (double)(bendToX - bendFromX), 0.0, 1.0));
      return Lerp(wandering, IntroHouse.Room.Bottom + 4, bent);
    }

    private static double Wobble(double t) => 1.2 * (2.0 * ValueNoise(t, 3.7) - 1.0);

    /// <summary>
    /// The scree heaped along the cliff's foot, rising towards the rock: higher than <c>WalkRules.MaxStep</c>, so nobody
    /// stands against the rock. The mesher starts a rise half a tile out in front of it, at the middle of the tile
    /// before, so a body by one row of scree still stood in the cliff's face; by two it stands at the scree's foot.
    /// </summary>
    private static double ScreeSurface(int tileX, int tileY, int fromCliff) =>
      GroundZ + ScreeRise + ScreeRisePerRow * (ScreeRows - fromCliff) + 0.4 * ValueNoise(tileX / 2.5 + 17.0, tileY / 2.5);

    private static double CliffSurface(int tileX, int tileY, int tilesFromOpen)
    {
      // The noise grows with the height, so the foot of the wall stays an even line and the ridge does not. Broad
      // humps and smaller knolls on them, and a slope that is steeper in some places than in others.
      var roughness = 0.65 * ValueNoise(tileX / 9.0, tileY / 9.0) + 0.35 * ValueNoise(tileX / 3.5, tileY / 3.5);
      var ridge = PeakNoise * Math.Min(1.0, tilesFromOpen / 12.0) * roughness;
      var rise = RisePerTile * (0.75 + 0.5 * ValueNoise(tileX / 23.0 + 7.0, tileY / 23.0));
      return GroundZ + FootRise + tilesFromOpen * rise + ridge;
    }

    /// <summary>Writes one voxel column of a chunk from the bottom up.</summary>
    private readonly struct Column
    {
      private readonly VoxelChunk _chunk;
      private readonly int _x;
      private readonly int _y;

      internal Column(VoxelChunk chunk, int x, int y)
      {
        _chunk = chunk;
        _x = x;
        _y = y;
      }

      /// <summary>Solid up to <paramref name="surface"/>: <paramref name="top"/> on top, soil under it, stone below.</summary>
      internal void Fill(double surface, byte top, byte under)
      {
        var fullVoxels = (int)Math.Floor(surface);
        for (var z = 0; z < fullVoxels; z++)
        {
          var material = z == fullVoxels - 1 ? top : z >= fullVoxels - 1 - SoilDepth ? under : Stone;
          Set(z, material, 255);
        }

        // A sliver too thin to store stays air rather than becoming a voxel of occupancy zero, which is not allowed.
        var topFill = (byte)Math.Round((surface - fullVoxels) * 255.0);
        if (topFill > 0)
        {
          Set(fullVoxels, top, topFill);
        }
      }

      /// <summary>A mud bed up to <paramref name="bedZ"/>, then water to half a voxel below the ground.</summary>
      internal void FillWater(int bedZ)
      {
        Fill(bedZ, Mud, Mud);
        for (var z = bedZ; z < GroundZ - 1; z++)
        {
          Set(z, Water, 255);
        }

        Set(GroundZ - 1, Water, WaterTopFill);
      }

      private void Set(int z, byte block, byte occupancy) => _chunk.ApplyEdit(_chunk.Index(_x, _y, z), block, occupancy);
    }

    /// <summary>Smooth noise in 0..1 from a hashed lattice, so the map is the same on every machine and run.</summary>
    internal static double ValueNoise(double x, double y)
    {
      var x0 = (int)Math.Floor(x);
      var y0 = (int)Math.Floor(y);
      var fx = SmoothStep(x - x0);
      var fy = SmoothStep(y - y0);

      var top = Lerp(Lattice(x0, y0), Lattice(x0 + 1, y0), fx);
      var bottom = Lerp(Lattice(x0, y0 + 1), Lattice(x0 + 1, y0 + 1), fx);
      return Lerp(top, bottom, fy);
    }

    private static double Lattice(int x, int y)
    {
      var hash = unchecked((uint)(x * 374761393 + y * 668265263));
      hash = unchecked((hash ^ (hash >> 13)) * 1274126177u);
      hash ^= hash >> 16;
      return (hash & 0xFFFF) / 65535.0;
    }

    private static double SmoothStep(double t) => t * t * (3.0 - 2.0 * t);

    private static double Lerp(double a, double b, double t) => a + (b - a) * t;
  }
}
