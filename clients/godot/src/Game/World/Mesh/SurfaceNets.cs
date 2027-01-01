using System;
using System.Numerics;
using System.Runtime.InteropServices;
using Godot;
using Vector2 = Godot.Vector2;
using Vector3 = Godot.Vector3;

namespace BestiaBehemothClient.Game.World.Mesh
{
  /// <summary>
  /// Turns a chunk's occupancy field into a mesh, reconstructing the sub-voxel surface the generator wrote.
  /// </summary>
  /// <remarks>
  /// Surface nets: one vertex per cell that straddles the surface, quads between the cells around each lattice
  /// edge that crosses it. Chosen over marching cubes for being a fifth of the code with no 256-case table, and
  /// over a heightfield mesher for working on caves, overhangs and bridge decks without a second code path.
  ///
  /// <para><b>Occupancy is a cell volume fraction, not a point sample.</b> That distinction is the whole reason
  /// this reads the terrain correctly. The scalar field is sampled at cell <i>corners</i>, and a corner's value is
  /// the average of the eight cells meeting at it. A surface written at 40.3 m gives cells
  /// <c>z39 = 1.0, z40 = 0.3, z41 = 0.0</c>, hence corner values <c>0.65</c> at lattice 40 and <c>0.15</c> at
  /// lattice 41, and the crossing at 0.5 lands on <c>40 + (0.65-0.5)/(0.65-0.15) = 40.3</c>. Exactly, for every
  /// value, because the averaging is linear and the interpolation inverts it. Treating occupancy as a density
  /// sampled at cell centres instead would misplace that surface and, worse, could never put it above
  /// <c>topCell + 0.5</c>.
  /// </para>
  ///
  /// <para>
  /// It also means nothing has to declare which way a fraction fills. A half-full cell with rock below it and a
  /// half-full cell with rock above it both give a crossing at the same place, with the normal pointing the other
  /// way - the neighbours decide, so a cave ceiling needs no convention that a hillside does not.
  /// </para>
  ///
  /// <para>
  /// <b>The cost of corner averaging is a resolution floor, and it is asymmetric.</b> The field is a two-cell-wide
  /// box blur of occupancy, so a corner only falls below the isolevel once more than half the material in some
  /// 2x2x2 voxel box is gone. That threshold is volumetric: sub-voxel occupancy does not lower it, because the blur
  /// only ever sees the total. And because the inside test is <c>&gt;= Iso</c>, the tie breaks toward solid - so a
  /// one-voxel-thick <i>void</i> collapses and a one-voxel-thick <i>solid</i> does not. A thin wall renders
  /// correctly, at its true thickness, because the air cell beside it has one corner at 0.0 and one at 0.5 and that
  /// straddles; the wall's own cells sit at 0.5 on both faces and emit nothing, but they do not need to.
  /// </para>
  ///
  /// <para>
  /// This used to be written the other way round - "a one-cell-thick feature collapses" - which is wrong in the
  /// direction that invites the worst fix, namely deleting thin geometry server-side to match a mesher that draws
  /// it perfectly well. What actually needs handling is the void: a single carved voxel emits nothing at all, and
  /// apparent bore runs about <c>2R - 1</c> for a carve of radius R, with nothing drawn below about R = 1.3. The
  /// server therefore enforces a minimum bore radius rather than asking this class to mesh a smaller one. See
  /// <c>CarveVisibilityTest</c>, which measures every number in this paragraph, and <c>CarveBrush.MIN_RADIUS</c>.
  /// </para>
  /// </remarks>
  public static class SurfaceNets
  {
    /// <summary>The level the surface is drawn at. Half full is the only value that reconstructs the generator's
    /// own surface elevation exactly.</summary>
    public const float Iso = 0.5f;

    /// <summary>Turns the summed occupancies of the eight cells at a corner into their average fraction.</summary>
    private const float Scale = 1.0f / (8.0f * 255.0f);

    /// <summary>The lowest sum that is at least <see cref="Iso"/>, so a corner is inside by comparing integers.</summary>
    private static readonly int Threshold = FindThreshold();

    /// <summary>Cells <see cref="AccumulateSurface"/> reads for a vertex's material: its own, then its six faces.</summary>
    private const int StencilLength = 7;

    /// <summary>Where the cell above the vertex sits in that stencil.</summary>
    /// <remarks>
    /// Named because it is the one cell never tested for a roof, and a bare <c>2</c> at the test would read as an
    /// off-by-one waiting to be tidied away. See <see cref="AccumulateSurface"/> for why it is exempt.
    /// </remarks>
    private const int StencilAbove = 2;

    /// <summary>
    /// The stencil's cells, in the order they are scored.
    /// </summary>
    /// <remarks>
    /// The order is the tie-break and not a matter of taste: the argmax keeps the <i>first</i> cell of the highest
    /// score, so the vertex's own cell has to come first or a neighbour holding the same material at the same
    /// occupancy would displace it. Two chunks meshing a shared seam vertex walk this in the same order over the
    /// same bytes, which is half of why they agree; the other half is that every step of the arithmetic is integer.
    /// </remarks>
    private static void FillStencil(Span<int> cells, int cell, int depth, int row)
    {
      cells[0] = cell;
      cells[1] = cell - 1;
      cells[StencilAbove] = cell + 1;
      cells[3] = cell - depth;
      cells[4] = cell + depth;
      cells[5] = cell - row;
      cells[6] = cell + row;
    }

    /// <summary>Cube corner offsets, indexed by <c>i + 2j + 4k</c>.</summary>
    private static readonly int[] OffsetX = { 0, 1, 0, 1, 0, 1, 0, 1 };
    private static readonly int[] OffsetY = { 0, 0, 1, 1, 0, 0, 1, 1 };
    private static readonly int[] OffsetZ = { 0, 0, 0, 0, 1, 1, 1, 1 };

    /// <summary>The twelve cube edges as corner-index pairs: four along x, then y, then z.</summary>
    private static readonly int[] EdgeA = { 0, 2, 4, 6, 0, 1, 4, 5, 0, 1, 2, 3 };
    private static readonly int[] EdgeB = { 1, 3, 5, 7, 2, 3, 6, 7, 4, 5, 6, 7 };

    /// <summary>The edges that cross the surface, one bit each, by which of the eight corners are inside.</summary>
    private static readonly ushort[] CrossedEdges = BuildCrossedEdges();

    /// <summary>
    /// The working buffers of one mesher thread.
    /// </summary>
    /// <remarks>
    /// Meshing a chunk needs well over a megabyte of working set and a login meshes hundreds, so each thread keeps
    /// one of these and only ever grows it.
    /// </remarks>
    private sealed class Scratch
    {
      internal readonly TerrainPatch Patch = new();

      internal byte[] Masked = Array.Empty<byte>();

      /// <summary>The eight-cell sums of the surface being meshed. See <see cref="SumCorners"/>.</summary>
      internal ushort[] Field = Array.Empty<ushort>();

      /// <summary>For a fluid pass, the sums of that fluid and the ground together.</summary>
      internal ushort[] Backing = Array.Empty<ushort>();

      internal ushort[] Pairs = Array.Empty<ushort>();

      /// <summary>
      /// The vertex of each cell, or -1 for a cell with none. All -1 between two surfaces: the pass that writes a
      /// vertex takes it out again.
      /// </summary>
      internal int[] VertexAt = Array.Empty<int>();

      // By vertex, <see cref="Capacity"/> long.
      internal Vector3[] Vertices = Array.Empty<Vector3>();
      internal Vector3[] Normals = Array.Empty<Vector3>();
      internal Color[] Colours = Array.Empty<Color>();
      internal int[] Cells = Array.Empty<int>();

      /// <summary>
      /// Which of the four quads around each vertex of a water sheet exist, for finding its edge along the shore.
      /// </summary>
      internal int[] QuadsAround = Array.Empty<int>();

      /// <summary>
      /// One per custom vertex channel, four slots packed into each vertex's word, because four bytes per vertex is
      /// the shape ArrayMesh wants an eight-bit custom channel in. There is no fifth channel: Godot offers four.
      /// </summary>
      internal readonly uint[][] Weights = new uint[BlockAppearance.Slots / 4][];

      internal int[] Indices = Array.Empty<int>();

      internal readonly int[] SlotWeights = new int[BlockAppearance.Slots];

      internal int Capacity => Vertices.Length;

      internal Scratch()
      {
        GrowVertices(8192);
      }

      internal void GrowVertices(int capacity)
      {
        Array.Resize(ref Vertices, capacity);
        Array.Resize(ref Normals, capacity);
        Array.Resize(ref Colours, capacity);
        Array.Resize(ref Cells, capacity);
        Array.Resize(ref QuadsAround, capacity);

        for (var channel = 0; channel < Weights.Length; channel++)
        {
          Array.Resize(ref Weights[channel], capacity);
        }
      }

      internal void GrowCells(int cells)
      {
        if (VertexAt.Length >= cells)
        {
          return;
        }

        Masked = new byte[cells];
        Field = new ushort[cells];
        Backing = new ushort[cells];
        Pairs = new ushort[cells];
        VertexAt = new int[cells];
        Array.Fill(VertexAt, -1);
      }
    }

    [ThreadStatic] private static Scratch _scratch;

    /// <summary>
    /// Meshes one surface of a patch, or returns <c>null</c> if that surface has no geometry in this chunk.
    /// </summary>
    /// <param name="patch">The gathered cells.</param>
    /// <param name="includeMask">0xFF for block ids belonging to this surface, 0 for the rest. Masking the
    /// occupancy rather than the block id is what makes water and terrain two runs of the same code.</param>
    /// <param name="appearance">Vertex colours.</param>
    /// <param name="voxelSize">Metres per voxel, from the world info.</param>
    /// <param name="kind">
    /// Which surface this pass is drawing. It decides only whether the solid/fluid interface is reachable: that
    /// boundary bounds the ground and the fluid both, and the terrain pass is the one that draws it.
    /// </param>
    public static ChunkSurface Build(
      TerrainPatch patch, byte[] includeMask, BlockAppearance appearance, float voxelSize,
      BlockAppearance.SurfaceKind kind, ShoreField shore = null)
    {
      var scratch = _scratch ?? new Scratch();

      // Given back at the end, so a build that throws halfway leaves no half-used buffers to the next one.
      _scratch = null;
      var surface = Build(scratch, patch, includeMask, appearance, voxelSize, kind, shore);
      _scratch = scratch;

      return surface;
    }

    private static ChunkSurface Build(
      Scratch scratch, TerrainPatch patch, byte[] includeMask, BlockAppearance appearance, float voxelSize,
      BlockAppearance.SurfaceKind kind, ShoreField shore)
    {
      var drawsTheBed = kind == BlockAppearance.SurfaceKind.Terrain;

      scratch.GrowCells(patch.CellCount);
      if (!BuildFields(scratch, patch, includeMask, appearance, kind))
      {
        return null;
      }

      var carriesEdge = shore != null && kind == BlockAppearance.SurfaceKind.Water;
      var count = EmitVertices(scratch, patch, includeMask, appearance, voxelSize, drawsTheBed, carriesEdge);
      if (count == 0)
      {
        return null;
      }

      var indices = BuildQuads(scratch, patch, count, !drawsTheBed);

      for (var i = 0; i < count; i++)
      {
        scratch.VertexAt[scratch.Cells[i]] = -1;
      }

      if (indices == 0)
      {
        return null;
      }

      var vertices = scratch.Vertices.AsSpan(0, count);
      if (shore != null && drawsTheBed)
      {
        ShapeShore(shore, voxelSize, vertices);
      }
      else if (carriesEdge)
      {
        CarrySheetToShore(shore, voxelSize, vertices, scratch.QuadsAround);
      }

      return new ChunkSurface
      {
        Vertices = vertices.ToArray(),
        Normals = scratch.Normals.AsSpan(0, count).ToArray(),
        Colours = scratch.Colours.AsSpan(0, count).ToArray(),
        SlotWeights0 = BytesOf(scratch.Weights[0], count),
        SlotWeights1 = BytesOf(scratch.Weights[1], count),
        SlotWeights2 = BytesOf(scratch.Weights[2], count),
        SlotWeights3 = BytesOf(scratch.Weights[3], count),
        Indices = scratch.Indices.AsSpan(0, indices).ToArray()
      };
    }

    private static byte[] BytesOf(uint[] weights, int count) =>
      MemoryMarshal.AsBytes(weights.AsSpan(0, count)).ToArray();

    /// <summary>
    /// Emits a vertex for every cell the surface passes through, and returns how many there are.
    /// </summary>
    /// <remarks>
    /// Over cells [1, Width-2] on each horizontal axis and [1, Depth-2] vertically: this chunk's own cells plus the
    /// one just below each low edge, which the quads on that edge are built from.
    /// </remarks>
    private static int EmitVertices(
      Scratch scratch, TerrainPatch patch, byte[] includeMask, BlockAppearance appearance, float voxelSize,
      bool drawsTheBed, bool carriesEdge)
    {
      var width = patch.Width;
      var depth = patch.Depth;
      var words = patch.Words;
      var row = width * depth;
      var field = scratch.Field;
      var backing = drawsTheBed ? null : scratch.Backing;
      var active = patch.ActiveMask(drawsTheBed);

      Span<ushort> corner = stackalloc ushort[8];
      Span<ushort> backingCorner = stackalloc ushort[8];
      var count = 0;

      for (var py = 1; py <= width - 2; py++)
      {
        for (var px = 1; px <= width - 2; px++)
        {
          var column = py * width + px;

          for (var word = 0; word < words; word++)
          {
            var bits = active[column * words + word] & VisitedBits(word, depth);

            for (; bits != 0; bits &= bits - 1)
            {
              var pz = word * 64 + BitOperations.TrailingZeroCount(bits);
              var cell = column * depth + pz;

              ReadCorners(field, cell, depth, row, corner);

              var inside = 0;
              for (var c = 0; c < 8; c++)
              {
                inside |= (corner[c] >= Threshold ? 1 : 0) << c;
              }

              if (inside == 0 || inside == 255)
              {
                continue;
              }

              if (backing != null)
              {
                ReadCorners(backing, cell, depth, row, backingCorner);
              }

              if (count == scratch.Capacity)
              {
                scratch.GrowVertices(count * 2);
              }

              if (!TryEmitVertex(
                    scratch, count, patch, corner, backing == null ? default : backingCorner, inside,
                    px, py, pz, includeMask, appearance, voxelSize))
              {
                continue;
              }

              scratch.VertexAt[cell] = count;
              scratch.Cells[count] = cell;
              if (carriesEdge)
              {
                scratch.QuadsAround[count] = LevelQuadsAround(inside, backingCorner);
                JoinLevelStep(scratch, count, scratch.VertexAt[cell - 1], voxelSize);
              }

              count++;
            }
          }
        }
      }

      return count;
    }

    /// <summary>The bits of a mask word that stand for a patch z from 1 to Depth - 2.</summary>
    private static ulong VisitedBits(int word, int depth)
    {
      var bits = word == 0 ? ~1UL : ~0UL;
      var last = depth - 2 - word * 64;

      return last >= 63 ? bits : last < 0 ? 0 : bits & ((2UL << last) - 1);
    }

    private static void ReadCorners(ushort[] field, int cell, int depth, int row, Span<ushort> corner)
    {
      corner[0] = field[cell];
      corner[1] = field[cell + depth];
      corner[2] = field[cell + row];
      corner[3] = field[cell + row + depth];
      corner[4] = field[cell + 1];
      corner[5] = field[cell + depth + 1];
      corner[6] = field[cell + row + 1];
      corner[7] = field[cell + row + depth + 1];
    }

    private static int FindThreshold()
    {
      var sum = 0;
      while (sum * Scale < Iso)
      {
        sum++;
      }

      return sum;
    }

    private static ushort[] BuildCrossedEdges()
    {
      var crossed = new ushort[256];
      for (var inside = 0; inside < crossed.Length; inside++)
      {
        for (var edge = 0; edge < 12; edge++)
        {
          if (((inside >> EdgeA[edge]) & 1) != ((inside >> EdgeB[edge]) & 1))
          {
            crossed[inside] |= (ushort)(1 << edge);
          }
        }
      }

      return crossed;
    }

    /// <summary>
    /// Lays the ground near a shoreline onto a beach profile that crosses the water at a clear slope, along the
    /// smooth curve <see cref="ShoreField"/> found - see <see cref="ShoreField.ShapeHeight"/> for the profile.
    /// </summary>
    /// <remarks>
    /// The ground is under the water on one side and out of it on the other by a margin the depth buffer
    /// resolves, so the waterline a player sees is the curve rather than wherever four-millimetre occupancy steps
    /// happen to put the ground a hair above or below the water.
    ///
    /// <para>
    /// The water's sheet stops short of the curve in a staircase on the voxel grid, so it is carried on under the
    /// bank by <see cref="CarrySheetToShore"/>. That once laid slivers of water over the sand, when the sand stood
    /// millimetres over the water; the profile now lifts it clear.
    /// </para>
    ///
    /// <para>
    /// What is drawn here stands off the ground the server walks on: up to <see cref="ShoreField.Lift"/> on land,
    /// more on the bed. Entities, props and flames are stood on it through
    /// <see cref="SurfaceProbe.ShapedSurfaceAt"/>, which shapes the probed height the same way.
    /// </para>
    /// </remarks>
    private static void ShapeShore(ShoreField shore, float voxelSize, Span<Vector3> vertices)
    {
      for (var i = 0; i < vertices.Length; i++)
      {
        var position = vertices[i];
        if (!shore.TryRead(position.X / voxelSize, position.Z / voxelSize, out var distance, out var level))
        {
          continue;
        }

        var height = position.Y / voxelSize;
        var shaped = ShoreField.ShapeHeight(height, distance, level);
        if (shaped != height)
        {
          vertices[i] = new Vector3(position.X, shaped * voxelSize, position.Z);
        }
      }
    }

    /// <summary>Voxels out from the shore within which a rim vertex is the sheet's edge against the bank.</summary>
    /// <remarks>The sheet's edge stops at most a voxel and a quarter short of the shore.</remarks>
    private const float RimReach = 1.6f;

    /// <summary>A vertex with a quad on all four sides, so inside the sheet rather than on its rim.</summary>
    private const int AllQuads = 0b1111;

    /// <summary>
    /// Which of a cell's four vertical edges <see cref="BuildQuads"/> builds a quad across, one bit each.
    /// </summary>
    /// <remarks>
    /// An edge that crosses the surface has none where the crossing is backed. That happens at a bank's corner once
    /// the water and the bank together fill half of it, so only at some levels of a river running downhill.
    /// </remarks>
    /// <param name="inside">Which corners are inside, a bit each: the low four of the cell, then the ones above.</param>
    private static int LevelQuadsAround(int inside, ReadOnlySpan<ushort> backingCorner)
    {
      var quads = (inside & AllQuads) ^ (inside >> 4);
      for (var c = 0; c < 4; c++)
      {
        var isLowerInside = ((inside >> c) & 1) != 0;
        if (backingCorner[isLowerInside ? c + 4 : c] >= Threshold)
        {
          quads &= ~(1 << c);
        }
      }

      return quads;
    }

    /// <summary>The furthest apart two stacked vertices are still one point of the water's surface, in voxels.</summary>
    private const float LevelStep = 0.25f;

    /// <summary>
    /// Joins a vertex to the one in the cell below it, where a river's level passes a whole voxel.
    /// </summary>
    /// <remarks>
    /// The sheet moves up a cell there and both cells hold a vertex, at nearly one height but apart sideways. The
    /// face between them would lie flat over the sheet as a dark sliver, and each would take itself for the sheet's
    /// rim. The upper one moves, because the slab below this one may draw the lower without holding the upper.
    /// </remarks>
    /// <param name="below">The vertex of the cell below, or -1.</param>
    private static void JoinLevelStep(Scratch scratch, int above, int below, float voxelSize)
    {
      var vertices = scratch.Vertices;
      if (below < 0 || Mathf.Abs(vertices[above].Y - vertices[below].Y) > LevelStep * voxelSize)
      {
        return;
      }

      vertices[above] = vertices[below];
      scratch.QuadsAround[above] |= scratch.QuadsAround[below];
      scratch.QuadsAround[below] = scratch.QuadsAround[above];
    }

    /// <summary>The furthest a vertex of the water's edge is carried, in voxels.</summary>
    /// <remarks>
    /// Where the field's slope is shallow, in the crook of a tight bay, the step it asks for runs wild.
    /// </remarks>
    private const float MaxCarry = 2.0f;

    /// <summary>
    /// Carries the vertices along the water sheet's edge out to <see cref="ShoreField.SheetReach"/> past the
    /// shoreline, under the bank <see cref="ShapeShore"/> lays there.
    /// </summary>
    /// <remarks>
    /// The sheet ends at the vertices of the last wet column, which form a staircase on the voxel grid wherever
    /// the coast runs. Each is moved up the shore field's gradient by as far as takes it to the same distance past
    /// the curve, so the edge runs along a contour of the field rather than the grid, and the line a player sees is
    /// where the beach crosses the water.
    ///
    /// <para>
    /// Which vertices move is decided by their cells' corners alone (<see cref="LevelQuadsAround"/>), and where
    /// they go by the field alone, so a vertex two chunks both emit on their shared border moves the same in both.
    /// Only the sheet's top moves: a vertex well off the water's level belongs to a face down the side, and one far
    /// out in the water is on the rim of a step in a river's level, not of its bank.
    /// </para>
    /// </remarks>
    private static void CarrySheetToShore(
      ShoreField shore, float voxelSize, Span<Vector3> vertices, int[] quadsAround)
    {
      const float Probe = 0.25f;

      for (var i = 0; i < vertices.Length; i++)
      {
        var position = vertices[i];
        var x = position.X / voxelSize;
        var z = position.Z / voxelSize;
        if (quadsAround[i] == AllQuads || !shore.TryRead(x, z, out var distance, out var level)
            || distance < -RimReach || distance >= ShoreField.SheetReach || Mathf.Abs(position.Y / voxelSize - level) > 0.5f)
        {
          continue;
        }

        shore.TryRead(x + Probe, z, out var east, out _);
        shore.TryRead(x - Probe, z, out var west, out _);
        shore.TryRead(x, z + Probe, out var south, out _);
        shore.TryRead(x, z - Probe, out var north, out _);
        var gradient = new Vector2(east - west, south - north) / (2.0f * Probe);
        var steepness = gradient.LengthSquared();
        if (steepness < 0.04f)
        {
          continue;
        }

        var carry = gradient * ((ShoreField.SheetReach - distance) / steepness);
        if (carry.Length() > MaxCarry)
        {
          carry = carry.Normalized() * MaxCarry;
        }

        vertices[i] = new Vector3(position.X + carry.X * voxelSize, position.Y, position.Z + carry.Y * voxelSize);
      }
    }

    /// <summary>
    /// Fills <see cref="Scratch.Field"/>, and for a fluid pass <see cref="Scratch.Backing"/>. False if the patch
    /// holds none of this surface's material.
    /// </summary>
    private static bool BuildFields(
      Scratch scratch, TerrainPatch patch, byte[] includeMask, BlockAppearance appearance,
      BlockAppearance.SurfaceKind kind)
    {
      var width = patch.Width;
      var depth = patch.Depth;

      if (kind == BlockAppearance.SurfaceKind.Terrain && patch.IsAllGround)
      {
        SumCorners(patch.Occupancies, scratch.Pairs, scratch.Field, width, depth);
        return true;
      }

      var masked = scratch.Masked.AsSpan(0, patch.CellCount);
      Mask(patch, includeMask, masked);
      if (masked.IndexOfAnyExcept((byte)0) < 0)
      {
        return false;
      }

      if (kind == BlockAppearance.SurfaceKind.Terrain)
      {
        SumCorners(masked, scratch.Pairs, scratch.Field, width, depth);
        return true;
      }

      var backedMask = appearance.BackedMaskOf(kind);
      FillUnderThinFluid(patch, includeMask, backedMask, masked);
      SumCorners(masked, scratch.Pairs, scratch.Field, width, depth);

      // The same field with the ground folded in.
      //
      // A crossing in the fluid's own field is that fluid's free surface only if the empty side is
      // genuinely empty - not merely empty <i>of this fluid</i>. Against a bank the empty side is full of
      // rock, and that face belongs to the terrain pass, which draws it opaque; drawing it here as well
      // puts a translucent wall over an opaque one.
      //
      // Asked per lattice edge rather than per cell, because a mask cannot express it: at a shoreline the
      // cell carrying the water's own top sheet is the same cell as the one carrying the bed.
      Mask(patch, backedMask, masked);
      SumCorners(masked, scratch.Pairs, scratch.Backing, width, depth);

      return true;
    }

    /// <summary>
    /// Every cell's occupancy, or zero where its block is not among <paramref name="include"/>.
    /// </summary>
    /// <remarks>
    /// Before the sums rather than in them: the surface a block belongs to is a property of the block, and asking
    /// about it once per cell instead of once per corner is eight times fewer lookups.
    /// </remarks>
    private static void Mask(TerrainPatch patch, byte[] include, Span<byte> masked)
    {
      var blocks = patch.Blocks;
      var occupancies = patch.Occupancies;

      for (var i = 0; i < masked.Length; i++)
      {
        masked[i] = (byte)(occupancies[i] & include[blocks[i]]);
      }
    }

    /// <summary>Counts the cell directly under a partial cell of this fluid as full, if the fluid lies on it.</summary>
    /// <remarks>
    /// Without this a fluid sheet thinner than a voxel never reaches the isolevel: each corner averages it with
    /// the empty cell below, so a flood that has spread out thin is not drawn at all. The crossings this adds
    /// lie against the ground, so they are backed and suppressed like any other bank. Only under a partial
    /// cell: a full one reaches the isolevel by itself, and filling under it too would hang a one-voxel skirt
    /// off every generated shoreline, whose last wet column stands beside a beach half a voxel lower.
    /// </remarks>
    /// <param name="floorMask">The cells a fluid can lie on.</param>
    private static void FillUnderThinFluid(
      TerrainPatch patch, byte[] includeMask, byte[] floorMask, Span<byte> masked)
    {
      var blocks = patch.Blocks;
      var occupancies = patch.Occupancies;
      var depth = patch.Depth;

      for (var i = 0; i < masked.Length - 1; i++)
      {
        var above = i + 1;

        if (masked[i] == 0 && includeMask[blocks[above]] != 0 && occupancies[above] != 255
            && above % depth != 0 && floorMask[blocks[i]] != 0)
        {
          masked[i] = 255;
        }
      }
    }

    /// <summary>
    /// Adds up the eight cells meeting at every corner, over the whole patch.
    /// </summary>
    /// <remarks>
    /// Not restricted by the active mask, deliberately. Leaving unmarked corners at zero would read as empty
    /// space, and the boundary between "computed" and "left at zero" is itself a sign change - so a solid chunk
    /// would grow a spurious surface wherever the mask happened to stop. There is no value that avoids this,
    /// because the correct value for an unmarked corner is whatever uniform run it sits in, which is exactly what
    /// skipping it fails to find out. The mask does its work one pass later, in <see cref="EmitVertices"/>, where
    /// the per-vertex cost actually is.
    ///
    /// <para>
    /// So this pass runs over every corner and has to be cheap per corner. An eight-cell sum is separable: summing
    /// pairs along z, then along y, then along x gives the same total in three passes of one add each. Eight
    /// occupancies fit a <c>ushort</c>, so every pass adds a whole vector of corners at once.
    /// </para>
    ///
    /// <para>
    /// The corners at index zero of an axis have no cell before them and are left at zero. No vertex reads one.
    /// </para>
    /// </remarks>
    /// <param name="pairs">Room for the sums along two axes.</param>
    private static void SumCorners(
      ReadOnlySpan<byte> occupancies, ushort[] pairs, ushort[] corners, int width, int depth)
    {
      var cells = occupancies.Length;
      var row = width * depth;
      var sums = corners.AsSpan(0, cells);
      var alongY = pairs.AsSpan(0, cells);

      for (var start = 0; start < cells; start += depth)
      {
        SumPairs(occupancies.Slice(start, depth), sums.Slice(start, depth));
      }

      alongY[..row].Clear();
      Add(sums[row..], sums[..(cells - row)], alongY[row..]);

      for (var start = 0; start < cells; start += row)
      {
        sums.Slice(start, depth).Clear();
        Add(
          alongY.Slice(start + depth, row - depth), alongY.Slice(start, row - depth),
          sums.Slice(start + depth, row - depth));
      }
    }

    /// <summary>Each cell of a column plus the one below it.</summary>
    private static void SumPairs(ReadOnlySpan<byte> column, Span<ushort> sums)
    {
      sums[0] = 0;

      var z = 1;
      for (; z <= column.Length - Vector<byte>.Count; z += Vector<byte>.Count)
      {
        System.Numerics.Vector.Widen(new Vector<byte>(column[z..]), out var low, out var high);
        System.Numerics.Vector.Widen(new Vector<byte>(column[(z - 1)..]), out var lowBelow, out var highBelow);
        (low + lowBelow).CopyTo(sums[z..]);
        (high + highBelow).CopyTo(sums[(z + Vector<ushort>.Count)..]);
      }

      for (; z < column.Length; z++)
      {
        sums[z] = (ushort)(column[z] + column[z - 1]);
      }
    }

    private static void Add(ReadOnlySpan<ushort> a, ReadOnlySpan<ushort> b, Span<ushort> sums)
    {
      var i = 0;
      for (; i <= sums.Length - Vector<ushort>.Count; i += Vector<ushort>.Count)
      {
        (new Vector<ushort>(a[i..]) + new Vector<ushort>(b[i..])).CopyTo(sums[i..]);
      }

      for (; i < sums.Length; i++)
      {
        sums[i] = (ushort)(a[i] + b[i]);
      }
    }

    /// <summary>Writes the vertex of one cell into the buffers at <paramref name="vertex"/>.</summary>
    /// <param name="backingCorner">Empty for the terrain pass.</param>
    /// <param name="inside">Which of the corners are inside the surface, a bit each.</param>
    /// <returns>
    /// Whether a vertex was emitted. False when every crossing this cell had was backed by the ground, which
    /// leaves the cell with no free surface to put a vertex on.
    /// </returns>
    private static bool TryEmitVertex(
      Scratch scratch, int vertex, TerrainPatch patch, ReadOnlySpan<ushort> sums, ReadOnlySpan<ushort> backingCorner,
      int inside, int px, int py, int pz, byte[] includeMask, BlockAppearance appearance, float voxelSize)
    {
      Span<float> corner = stackalloc float[8];
      for (var c = 0; c < corner.Length; c++)
      {
        corner[c] = sums[c] * Scale;
      }

      float sumX = 0.0f, sumY = 0.0f, sumZ = 0.0f;
      var crossings = 0;

      for (int edges = CrossedEdges[inside]; edges != 0; edges &= edges - 1)
      {
        var edge = BitOperations.TrailingZeroCount(edges);
        var a = EdgeA[edge];
        var b = EdgeB[edge];

        var fa = corner[a];
        var fb = corner[b];

        // The empty side of this crossing, and whether it is actually empty. Suppressed here as well as in
        // BuildQuads, and not as polish: a suppressed crossing left in the average drags the vertex sideways
        // and down toward a face that is never drawn, which is what made a shoreline read as a staircase.
        if (!backingCorner.IsEmpty && backingCorner[((inside >> a) & 1) != 0 ? b : a] >= Threshold)
        {
          continue;
        }

        var t = (fa - Iso) / (fa - fb);

        sumX += OffsetX[a] + t * (OffsetX[b] - OffsetX[a]);
        sumY += OffsetY[a] + t * (OffsetY[b] - OffsetY[a]);
        sumZ += OffsetZ[a] + t * (OffsetZ[b] - OffsetZ[a]);
        crossings++;
      }

      // Every crossing was against the ground, so this cell carries no free surface of its own.
      if (crossings == 0)
      {
        return false;
      }

      var inverse = 1.0f / crossings;

      // Voxel-space position of this cell's low corner. Z is the vertical axis on the server, and index zero is
      // sea level rather than a world floor, so a negative chunk z is normal.
      var voxelX = (float)((long)patch.Key.X * patch.Size + px - TerrainPatch.ApronLow);
      var voxelY = (float)((long)patch.Key.Y * patch.Size + py - TerrainPatch.ApronLow);
      var voxelZ = (float)((long)patch.Key.Z * patch.Height + patch.LocalZOf(pz));

      // Server (x, y, z) is Godot (x, z, y) - the same swap PositionComponent does for entities.
      scratch.Vertices[vertex] = new Vector3(
        (voxelX + sumX * inverse) * voxelSize,
        (voxelZ + sumZ * inverse) * voxelSize,
        (voxelY + sumY * inverse) * voxelSize);

      // Gradient of the field across the cube. It points into the material, because occupancy is high inside, so
      // the outward normal is its negation.
      var gradientX = corner[1] + corner[3] + corner[5] + corner[7]
                      - (corner[0] + corner[2] + corner[4] + corner[6]);
      var gradientY = corner[2] + corner[3] + corner[6] + corner[7]
                      - (corner[0] + corner[1] + corner[4] + corner[5]);
      var gradientZ = corner[4] + corner[5] + corner[6] + corner[7]
                      - (corner[0] + corner[1] + corner[2] + corner[3]);

      var normal = new Vector3(-gradientX, -gradientZ, -gradientY);
      scratch.Normals[vertex] = normal.LengthSquared() > 1e-12f ? normal.Normalized() : Vector3.Up;

      Array.Clear(scratch.SlotWeights);
      var cell = (py * patch.Width + px) * patch.Depth + pz;
      var dominant = AccumulateSurface(patch, cell, includeMask, appearance, scratch.SlotWeights);

      // Terrain alone carries its slot in alpha; water and lava keep theirs for their own materials.
      scratch.Colours[vertex] = appearance.SurfaceOf(dominant) == BlockAppearance.SurfaceKind.Terrain
        ? appearance.TintOf(dominant)
        : appearance.ColourOf(dominant);
      PackWeights(scratch.SlotWeights, appearance.SlotOf(dominant), scratch.Weights, vertex);

      return true;
    }

    /// <summary>
    /// What this vertex is made of: how much of each texture slot, and which single material tints it.
    /// </summary>
    /// <remarks>
    /// Seven cells are in reach: the one holding the vertex and its six face neighbours. On a vertical face the
    /// vertex's own cell is air and the material is entirely in the neighbours, which is why the neighbours are
    /// read at all. Masked by the surface being built, so the water pass cannot pick up the riverbed.
    ///
    /// <para>
    /// <b>A cell with this surface's material directly above it is buried, and buried cells do not count.</b>
    /// Occupancy fills a cell from the bottom, so anything standing in the cell overhead covers this one
    /// completely - not mostly, completely. Scoring every cell by its occupancy and taking the largest asks how
    /// much material each cell holds, and answers that correctly; the question this function is actually being
    /// asked is what the surface is made of, and a buried cell is not a minority of that, it is none of it.
    ///
    /// <para>
    /// It matters because of the shape the generator writes. <c>ChunkMaterializer</c> sets
    /// <c>soilTop = capTop - 1</c>, so a surface cap is <b>one voxel</b>, and it fills everything it wrote
    /// completely except the topmost, so that cap is also the <b>only partial one</b>. A metre of turf over dirt
    /// therefore scored the dirt at 255 against the grass at 77, and every meadow in the world was tinted with
    /// the soil under it and splatted about two fifths soil - which is also why the ground read brown at
    /// distance, since <c>terrain_common.gdshaderinc</c> reproduces the palette colour it is handed exactly.
    /// </para>
    ///
    /// <para>
    /// The rule is deliberately not "the cell holding the vertex wins". Where the ground slopes, the mesher emits
    /// a second vertex per lattice crossing whose own cell is the full soil under the cap - about one vertex in
    /// five on a one-in-four slope - and a rule keyed on the vertex's own cell leaves exactly those speckled with
    /// the buried material. Keyed on what is overhead, the same test covers them.
    /// </para>
    /// </para>
    ///
    /// <para>
    /// <b>Where everything in reach is buried, nothing is skipped.</b> That is not a safety net, it is the
    /// vertical-face case: beside a dug shaft the vertex sits in air, the only cell holding anything is the wall
    /// beside it, and the wall has more wall on top of it. Falling back to the plain scan there gives what this
    /// function has always given. It also keeps <see cref="PackWeights"/>' grey fallback as unreachable as it was.
    /// </para>
    ///
    /// <para>
    /// The cell above the vertex is the one exception, never tested for a roof. It is the carrier for a cave
    /// ceiling, where the material hangs over a vertex sitting in air; the cell that would bury it is two up,
    /// outside the stencil, and outside the patch entirely at the top of a column, where two chunks meshing the
    /// same seam would not agree about it. Material two cells overhead cannot bury a vertex that straddles here
    /// in any case.
    /// </para>
    ///
    /// <para>
    /// <b>This borrows a convention the rest of the file does not need</b> - see the class remarks, which point
    /// out that a crossing needs no declaration of which way a fraction fills. Reading a roof does. It holds
    /// because <c>ChunkMaterializer.carve</c> writes ceilings by the centre rule and never leaves a fractional
    /// voxel with a full one above it, which is a rule enforced in another module, in another language, and
    /// tested on neither side.
    /// </para>
    ///
    /// <para>
    /// <b>The two answers come from the same scan but not from the same rule, and that is deliberate.</b> Slot
    /// weights accumulate, because the point of them is that a grass-to-sand boundary is a gradient rather than a
    /// step. The tint takes the single fullest cell - the argmax this function has always returned - because
    /// averaging it would destroy the one thing the palette's colours are load bearing for. An ore voxel in a
    /// granite wall would come back as a sixth of a copper stain instead of copper, and
    /// <c>BlockAppearance</c>'s ore rows exist precisely so a player can tell the rim of a body from its middle.
    /// Grain blends; hue does not.
    /// </para>
    ///
    /// <para>
    /// <b>Every arithmetic step here is integer, and the seams depend on it.</b> The cell on a chunk's high edge
    /// is meshed by that chunk and by its neighbour both, and the two must agree to the bit or the boundary shows
    /// a hairline of the wrong material. They read the same eleven cells - seven scored and four roofs over the
    /// laterals, the aprons guarantee all of them - so identical integer operations over identical bytes give
    /// identical results. Floating-point accumulation would be deterministic too, but only for as long as nobody
    /// reorders the sum.
    /// </para>
    /// </remarks>
    private static byte AccumulateSurface(
      TerrainPatch patch, int cell, byte[] includeMask, BlockAppearance appearance, int[] weights)
    {
      var blocks = patch.Blocks;

      // Every cell read here is inside the patch: a vertex keeps a cell away from its edges on all sides, and the
      // one cell that would look two up from there is the one never asked for its roof.
      Span<int> cells = stackalloc int[StencilLength];
      FillStencil(cells, cell, patch.Depth, patch.Width * patch.Depth);

      Span<int> scores = stackalloc int[StencilLength];

      var roofed = 0u;
      var exposed = false;

      for (var i = 0; i < StencilLength; i++)
      {
        scores[i] = ScoreAt(patch, includeMask, cells[i]);

        if (i != StencilAbove && ScoreAt(patch, includeMask, cells[i] + 1) > 0)
        {
          roofed |= 1u << i;
        }
        else
        {
          // Only a cell that is both unburied and holds something keeps the scan from falling back, so a wall
          // seen edge-on - every candidate roofed by more wall - still names its own material.
          exposed |= scores[i] > 0;
        }
      }

      var best = (byte)VoxelChunk.AirBlockId;
      var bestScore = -1;

      for (var i = 0; i < StencilLength; i++)
      {
        if (exposed && (roofed & (1u << i)) != 0)
        {
          continue;
        }

        // Air and every material masked out of this surface score zero, so they weigh nothing. The argmax still
        // considers them, because a vertex whose whole neighbourhood scores zero has to name some material and
        // the one it used to name is the one it still does.
        var block = blocks[cells[i]];
        weights[(int)appearance.SlotOf(block)] += scores[i];

        if (scores[i] > bestScore)
        {
          bestScore = scores[i];
          best = block;
        }
      }

      return bestScore > 0 ? best : AccumulateBlurReach(patch, cell, includeMask, appearance, weights);
    }

    /// <summary>
    /// The material of a vertex whose seven cells hold none of this surface, read off the 3x3x3 cells the field is
    /// blurred over - the cells that put the vertex there.
    /// </summary>
    /// <remarks>
    /// Reachable where the surface meets another one at a corner: at a stepped shore the vertex over the water
    /// beside a bank's corner has water below it, air around it, and the bank only diagonally. Its seven cells
    /// score nothing and it was drawn the grey of an unknown material, a wedge on the bank at every step of the
    /// shore. The blur's reach lies inside the patch wherever the vertex does, so both chunks meshing a seam read
    /// the same cells in the same order, and the arithmetic stays integer.
    /// </remarks>
    private static byte AccumulateBlurReach(
      TerrainPatch patch, int centre, byte[] includeMask, BlockAppearance appearance, int[] weights)
    {
      var best = (byte)VoxelChunk.AirBlockId;
      var bestScore = 0;

      for (var dz = -1; dz <= 1; dz++)
      for (var dy = -1; dy <= 1; dy++)
      for (var dx = -1; dx <= 1; dx++)
      {
        var cell = centre + (dy * patch.Width + dx) * patch.Depth + dz;
        var block = patch.Blocks[cell];
        var score = ScoreAt(patch, includeMask, cell);
        if (score == 0)
        {
          continue;
        }

        weights[(int)appearance.SlotOf(block)] += score;
        if (score > bestScore)
        {
          bestScore = score;
          best = block;
        }
      }

      return best;
    }

    /// <summary>How much this cell contributes to this surface.</summary>
    private static int ScoreAt(TerrainPatch patch, byte[] includeMask, int cell) =>
      patch.Occupancies[cell] & includeMask[patch.Blocks[cell]];

    /// <summary>
    /// Scales the accumulated weights to bytes summing to exactly 255 and packs them into the channels.
    /// </summary>
    /// <remarks>
    /// Exactly 255 rather than approximately, so the shader can treat the weights as a partition and skip a
    /// normalising divide per pixel. Flooring every slot leaves a shortfall of at most <c>Slots - 1</c>, and it
    /// all goes to the dominant slot: it is the largest, so it absorbs seven parts in 255 invisibly, and picking
    /// it needs no tie-break - which matters more than the accuracy, because a rule that resolved ties by
    /// scanning could resolve them differently for the two chunks that share a seam vertex.
    ///
    /// <para>
    /// A vertex whose neighbourhood is entirely air or entirely some other surface's material gets no weight at
    /// all. That is not supposed to happen - a vertex exists because the field straddles the isolevel nearby, and
    /// <see cref="AccumulateBlurReach"/> reads every cell the field averages once the seven come up empty. Should
    /// it happen anyway, grey is the answer, because grey is what an unknown material looks like everywhere else here.
    /// </para>
    /// </remarks>
    private static void PackWeights(
      int[] weights, BlockAppearance.SurfaceSlot dominant, uint[][] channels, int vertex)
    {
      var total = 0;
      for (var slot = 0; slot < BlockAppearance.Slots; slot++)
      {
        total += weights[slot];
      }

      if (total <= 0)
      {
        weights[(int)BlockAppearance.SurfaceSlot.Neutral] = 1;
        total = 1;
        dominant = BlockAppearance.SurfaceSlot.Neutral;
      }

      var assigned = 0;
      for (var slot = 0; slot < BlockAppearance.Slots; slot++)
      {
        var share = weights[slot] * 255 / total;

        weights[slot] = share;
        assigned += share;
      }

      weights[(int)dominant] += 255 - assigned;

      // Read back as bytes in memory order, so the first slot goes into the lowest one.
      for (var channel = 0; channel < channels.Length; channel++)
      {
        var first = channel * 4;
        channels[channel][vertex] = (uint)(
          weights[first] | (weights[first + 1] << 8) | (weights[first + 2] << 16) | (weights[first + 3] << 24));
      }
    }

    /// <summary>
    /// Stitches the vertices into quads, one per lattice edge that crosses the surface. Returns the index count.
    /// </summary>
    /// <remarks>
    /// Walks the vertices rather than the cells: a crossing edge is one of the twelve of the cell whose low corner it
    /// leaves, so that cell has a vertex.
    ///
    /// <para>
    /// The bounds are the seam contract. This chunk owns the lattice edges at local <c>[0, Size)</c> on each
    /// horizontal axis, so its neighbour owns the ones at <c>Size</c> - which are that neighbour's own zero. Every
    /// shared face is drawn once, by exactly one of the two chunks.
    /// </para>
    ///
    /// <para>
    /// Winding is emitted counter-clockwise as seen from the empty side, in the server's right-handed Z-up frame.
    /// Mapping to Godot swaps two axes, which is a reflection and flips orientation, and Godot treats clockwise as
    /// front-facing - the two cancel, so the index order carries over unchanged. If terrain ever renders as
    /// backfaces, this comment and a reversal here are the place to look.
    /// </para>
    /// </remarks>
    private static int BuildQuads(Scratch scratch, TerrainPatch patch, int count, bool isFluid)
    {
      var width = patch.Width;
      var depth = patch.Depth;
      var row = width * depth;

      var field = scratch.Field;
      var backing = isFluid ? scratch.Backing : null;
      var vertexAt = scratch.VertexAt;

      // Three edges to a vertex, six indices to an edge.
      if (scratch.Indices.Length < count * 18)
      {
        scratch.Indices = new int[count * 18];
      }

      var indices = scratch.Indices;
      var written = 0;

      var lo = TerrainPatch.ApronLow;
      var hi = lo + patch.Size - 1;

      for (var vertex = 0; vertex < count; vertex++)
      {
        var cell = scratch.Cells[vertex];
        var (column, pz) = Math.DivRem(cell, depth);
        var (py, px) = Math.DivRem(column, width);

        if (px < lo || px > hi || py < lo || py > hi || pz < lo)
        {
          continue;
        }

        var inside = field[cell] >= Threshold;

        // An edge along x. Its four cells are at cell x = px, straddling y and z - and the counter-clockwise
        // order for a face whose normal is +x runs (y-,z-), (y+,z-), (y+,z+), (y-,z+).
        if (IsFreeFace(field, backing, cell, cell + depth, inside))
        {
          written = AddQuad(
            indices, written, vertexAt[cell - row - 1], vertexAt[cell - 1], vertexAt[cell], vertexAt[cell - row], inside);
        }

        // Along y: normal +y, so the cyclic pair is (z, x).
        if (IsFreeFace(field, backing, cell, cell + row, inside))
        {
          written = AddQuad(
            indices, written, vertexAt[cell - depth - 1], vertexAt[cell - depth], vertexAt[cell], vertexAt[cell - 1],
            inside);
        }

        // Along z: normal +z, so the cyclic pair is (x, y).
        if (IsFreeFace(field, backing, cell, cell + 1, inside))
        {
          written = AddQuad(
            indices, written, vertexAt[cell - row - depth], vertexAt[cell - row], vertexAt[cell],
            vertexAt[cell - depth], inside);
        }
      }

      return written;
    }

    /// <summary>
    /// Whether the surface crosses the lattice edge from <paramref name="a"/> to <paramref name="b"/>, and the empty
    /// side of the crossing is not filled by something else.
    /// </summary>
    /// <remarks>
    /// The same decision <see cref="TryEmitVertex"/> makes, and it has to be: the two agree by construction
    /// because both read the same lattice edge out of the same two fields. Every one of the four cells around
    /// a kept edge has that edge among its own twelve and computes this identically, so a kept edge always
    /// has its four vertices - which is the invariant <see cref="AddQuad"/> relies on.
    /// </remarks>
    /// <param name="inside">Whether <paramref name="a"/> is inside the surface.</param>
    private static bool IsFreeFace(ushort[] field, ushort[] backing, int a, int b, bool inside)
    {
      if (field[b] >= Threshold == inside)
      {
        return false;
      }

      // Whichever end is below the isosurface is the empty one.
      return backing == null || backing[inside ? b : a] < Threshold;
    }

    /// <summary>Writes a quad as two triangles at <paramref name="at"/>, and returns where the next one goes.</summary>
    private static int AddQuad(int[] indices, int at, int a, int b, int c, int d, bool forward)
    {
      // Surface nets guarantees all four cells around a crossing edge have a crossing of their own, so a missing
      // vertex would mean the field and the mask disagree. Dropping the quad keeps a bug from becoming a crash.
      if ((a | b | c | d) < 0)
      {
        return at;
      }

      indices[at] = a;
      indices[at + 1] = forward ? b : d;
      indices[at + 2] = c;

      indices[at + 3] = a;
      indices[at + 4] = c;
      indices[at + 5] = forward ? d : b;

      return at + 6;
    }

    /// <summary>Meshes every surface of a chunk.</summary>
    /// <remarks>
    /// One pass per <see cref="BlockAppearance.SurfaceKind"/> the palette actually uses. A pass costs one linear
    /// scan of the patch to find that it is empty, which is why the <see cref="BlockAppearance.Occupies"/> gate
    /// is worth having: on nearly every chunk in the world the lava pass would be that scan and nothing else.
    /// </remarks>
    public static ChunkMesh Build(
      IChunkSource source, ChunkKey key, BlockAppearance appearance, float voxelSize, ChunkWrap wrap)
    {
      var scratch = _scratch ?? new Scratch();

      // Given back at the end, so a build that throws halfway leaves no half-used buffers to the next one.
      _scratch = null;
      var mesh = Build(scratch, source, key, appearance, voxelSize, wrap);
      _scratch = scratch;

      return mesh;
    }

    private static ChunkMesh Build(
      Scratch scratch, IChunkSource source, ChunkKey key, BlockAppearance appearance, float voxelSize, ChunkWrap wrap)
    {
      var patch = scratch.Patch;
      if (!patch.TryGather(source, key, wrap, appearance))
      {
        // Nothing to draw here - but if the slab below is not held, that is a provisional verdict rather than a
        // settled one, and saying so is the difference between a hole that heals and one that does not. A chunk
        // draws the surface at its own floor from itself and the slab beneath it together, and over open sea that
        // seam is the *only* surface there is: uniform water below, uniform air above, and a sheet between them
        // that neither slab can find alone. Reported as a debt so the renderer re-meshes when the water lands.
        //
        // Already canonical, and it has to be: z does not wrap, and this chunk's own key came from the server.
        var below = new ChunkKey(key.X, key.Y, key.Z - 1);

        return new ChunkMesh
        {
          Key = key,
          MissingNeighbours = source.Get(below) == null ? new[] { below } : Array.Empty<ChunkKey>()
        };
      }

      var shore = ShoreField.Build(source, key, wrap, appearance);
      var surfaces = new ChunkSurface[BlockAppearance.SurfaceKinds];
      var any = false;

      for (var kind = 0; kind < surfaces.Length; kind++)
      {
        var surface = (BlockAppearance.SurfaceKind)kind;
        if (!appearance.Occupies(surface) || (patch.IsAllGround && surface != BlockAppearance.SurfaceKind.Terrain))
        {
          continue;
        }

        surfaces[kind] = Build(
          scratch, patch, appearance.MaskOf(surface), appearance, voxelSize, surface, shore);
        any |= surfaces[kind] != null;
      }

      if (!any)
      {
        // Empty is a result, and it still owes whatever the patch had to guess about. Dropping those debts here
        // is the other half of how a provisional nothing turns permanent: the chunk installs owing nobody, so no
        // later arrival ever disturbs it.
        return new ChunkMesh { Key = key, MissingNeighbours = patch.MissingNeighbours };
      }

      return new ChunkMesh
      {
        Key = key,
        Surfaces = surfaces,
        MissingNeighbours = patch.MissingNeighbours
      };
    }
  }
}
