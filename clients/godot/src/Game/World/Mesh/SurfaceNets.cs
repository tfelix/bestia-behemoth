using System;
using System.Collections.Generic;
using Godot;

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

    /// <summary>Cells <see cref="AccumulateSurface"/> reads for a vertex's material: its own, then its six faces.</summary>
    private const int StencilLength = 7;

    /// <summary>Where the cell above the vertex sits in that stencil.</summary>
    /// <remarks>
    /// Named because it is the one cell never tested for a roof, and a bare <c>2</c> at the test would read as an
    /// off-by-one waiting to be tidied away. See <see cref="AccumulateSurface"/> for why it is exempt.
    /// </remarks>
    private const int StencilAbove = 2;

    /// <summary>
    /// The stencil offsets, in the order they are scored.
    /// </summary>
    /// <remarks>
    /// The order is the tie-break and not a matter of taste: the argmax keeps the <i>first</i> cell of the highest
    /// score, so the vertex's own cell has to come first or a neighbour holding the same material at the same
    /// occupancy would displace it. Two chunks meshing a shared seam vertex walk this in the same order over the
    /// same bytes, which is half of why they agree; the other half is that every step of the arithmetic is integer.
    /// </remarks>
    private static readonly int[] StencilX = { 0, 0, 0, -1, 1, 0, 0 };
    private static readonly int[] StencilY = { 0, 0, 0, 0, 0, -1, 1 };
    private static readonly int[] StencilZ = { 0, -1, 1, 0, 0, 0, 0 };

    /// <summary>Cube corner offsets, indexed by <c>i + 2j + 4k</c>.</summary>
    private static readonly int[] OffsetX = { 0, 1, 0, 1, 0, 1, 0, 1 };
    private static readonly int[] OffsetY = { 0, 0, 1, 1, 0, 0, 1, 1 };
    private static readonly int[] OffsetZ = { 0, 0, 0, 0, 1, 1, 1, 1 };

    /// <summary>The twelve cube edges as corner-index pairs: four along x, then y, then z.</summary>
    private static readonly int[] EdgeA = { 0, 2, 4, 6, 0, 1, 4, 5, 0, 1, 2, 3 };
    private static readonly int[] EdgeB = { 1, 3, 5, 7, 2, 3, 6, 7, 4, 5, 6, 7 };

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
      var drawsTheBed = kind == BlockAppearance.SurfaceKind.Terrain;

      var width = patch.Width;
      var depth = patch.Depth;

      var floorMask = drawsTheBed ? null : appearance.BackedMaskOf(kind);
      var field = BuildField(patch, includeMask, RentField(patch.CellCount), floorMask);
      if (field == null)
      {
        return null;
      }

      // For a fluid pass, the same field with the ground folded in.
      //
      // A crossing in the fluid's own field is that fluid's free surface only if the empty side is
      // genuinely empty - not merely empty <i>of this fluid</i>. Against a bank the empty side is full of
      // rock, and that face belongs to the terrain pass, which draws it opaque; drawing it here as well
      // puts a translucent wall over an opaque one, and before the bank was meshed at all it put a
      // translucent wall over nothing, which is what the dark slabs standing in the air were.
      //
      // Asked per lattice edge rather than per cell, because a mask cannot express it: at a shoreline the
      // cell carrying the water's own top sheet is the same cell as the one carrying the bed. That is the
      // mistake the subtraction in <see cref="TerrainPatch"/> used to make.
      var backing = drawsTheBed
        ? null
        : BuildField(patch, appearance.BackedMaskOf(kind), RentBacking(patch.CellCount));

      // -1 for a cell with no vertex. Indexed exactly like the cell arrays, so the quad pass can look up its four
      // corners-of-the-dual with no search.
      var vertexAt = RentVertexIndex(patch.CellCount);

      var vertices = new List<Vector3>(2048);
      var normals = new List<Vector3>(2048);
      var colours = new List<Color>(2048);

      // One list per custom vertex channel, four bytes per vertex each, because that is the shape ArrayMesh
      // wants an eight-bit custom channel in. An array rather than four locals so EmitVertex and PackWeights
      // take one parameter instead of four; there is no fifth channel, because Godot offers exactly four.
      var slotWeights = new List<byte>[BlockAppearance.Slots / 4];
      for (var channel = 0; channel < slotWeights.Length; channel++)
      {
        slotWeights[channel] = new List<byte>(2048 * 4);
      }

      var corner = new float[8];
      var backingCorner = backing == null ? null : new float[8];

      // Which of the four quads around each vertex of a water sheet exist, for finding its edge along the shore.
      var quadsAround = shore != null && kind == BlockAppearance.SurfaceKind.Water ? new List<int>(2048) : null;

      // Vertices for cells [1, Width-2] on each horizontal axis and [1, Depth-2] vertically: this chunk's own
      // cells plus the one just below each low edge, which the quads on that edge are built from.
      for (var py = 1; py <= width - 2; py++)
      {
        for (var px = 1; px <= width - 2; px++)
        {
          var mask = patch.ActiveMask(px - TerrainPatch.ApronLow, py - TerrainPatch.ApronLow, drawsTheBed);

          for (var pz = 1; pz <= depth - 2; pz++)
          {
            if ((mask[pz >> 6] & (1UL << (pz & 63))) == 0)
            {
              continue;
            }

            var inside = 0;
            for (var c = 0; c < 8; c++)
            {
              var lattice = Lattice(width, depth, px + OffsetX[c], py + OffsetY[c], pz + OffsetZ[c]);
              var value = field[lattice];
              corner[c] = value;

              if (backingCorner != null)
              {
                backingCorner[c] = backing[lattice];
              }

              if (value >= Iso)
              {
                inside++;
              }
            }

            if (inside == 0 || inside == 8)
            {
              continue;
            }

            if (EmitVertex(
                patch, field, corner, backingCorner, px, py, pz, includeMask, appearance, voxelSize,
                vertices, normals, colours, slotWeights))
            {
              var cell = (py * width + px) * depth + pz;
              vertexAt[cell] = vertices.Count - 1;

              if (quadsAround != null)
              {
                quadsAround.Add(LevelQuadsAround(corner, backingCorner));
                JoinLevelStep(vertices, quadsAround, vertexAt[cell - 1], voxelSize);
              }
            }
          }
        }
      }

      if (vertices.Count == 0)
      {
        return null;
      }

      var indices = BuildQuads(patch, field, backing, vertexAt);

      if (shore != null && drawsTheBed)
      {
        ShapeShore(shore, voxelSize, vertices);
      }
      else if (quadsAround != null)
      {
        CarrySheetToShore(shore, voxelSize, vertices, quadsAround);
      }

      if (indices.Count == 0)
      {
        return null;
      }

      return new ChunkSurface
      {
        Vertices = vertices.ToArray(),
        Normals = normals.ToArray(),
        Colours = colours.ToArray(),
        SlotWeights0 = slotWeights[0].ToArray(),
        SlotWeights1 = slotWeights[1].ToArray(),
        SlotWeights2 = slotWeights[2].ToArray(),
        SlotWeights3 = slotWeights[3].ToArray(),
        Indices = indices.ToArray()
      };
    }

    private static int Lattice(int width, int depth, int px, int py, int pz) => (py * width + px) * depth + pz;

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
    private static void ShapeShore(ShoreField shore, float voxelSize, List<Vector3> vertices)
    {
      for (var i = 0; i < vertices.Count; i++)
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
    private static int LevelQuadsAround(float[] corner, float[] backingCorner)
    {
      var quads = 0;
      for (var c = 0; c < 4; c++)
      {
        var lowerInside = corner[c] >= Iso;
        var crosses = lowerInside != corner[c + 4] >= Iso;
        if (crosses && backingCorner[lowerInside ? c + 4 : c] < Iso)
        {
          quads |= 1 << c;
        }
      }

      return quads;
    }

    /// <summary>The furthest apart two stacked vertices are still one point of the water's surface, in voxels.</summary>
    private const float LevelStep = 0.25f;

    /// <summary>
    /// Joins the newest vertex to the one in the cell below it, where a river's level passes a whole voxel.
    /// </summary>
    /// <remarks>
    /// The sheet moves up a cell there and both cells hold a vertex, at nearly one height but apart sideways. The
    /// face between them lay flat over the sheet, drawn as a dark sliver, and each took itself for the sheet's rim.
    /// The upper one moves, because the slab below this one may draw the lower without holding the upper.
    /// </remarks>
    private static void JoinLevelStep(List<Vector3> vertices, List<int> quadsAround, int below, float voxelSize)
    {
      if (below < 0)
      {
        return;
      }

      var above = vertices.Count - 1;
      if (Mathf.Abs(vertices[above].Y - vertices[below].Y) > LevelStep * voxelSize)
      {
        return;
      }

      vertices[above] = vertices[below];
      quadsAround[above] |= quadsAround[below];
      quadsAround[below] = quadsAround[above];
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
      ShoreField shore, float voxelSize, List<Vector3> vertices, List<int> quadsAround)
    {
      const float Probe = 0.25f;

      for (var i = 0; i < vertices.Count; i++)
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
    /// Averages the cell fractions into corner samples, over the whole patch.
    /// </summary>
    /// <remarks>
    /// Not restricted by the active mask, deliberately. Leaving unmarked corners at zero would read as empty
    /// space, and the boundary between "computed" and "left at zero" is itself a sign change - so a solid chunk
    /// would grow a spurious surface wherever the mask happened to stop. There is no value that avoids this,
    /// because the correct value for an unmarked corner is whatever uniform run it sits in, which is exactly what
    /// skipping it fails to find out. The mask does its work one pass later, in <see cref="Build"/>, where the
    /// per-vertex cost actually is.
    ///
    /// <para>
    /// So this pass runs over every corner and has to be cheap per corner. An eight-cell average is separable:
    /// summing pairs along z, then along y, then along x gives the same total in three passes of one add each
    /// instead of one pass of eight reads and eight mask lookups. Measured at about a fifth of the cost, which
    /// matters because this is the only part of meshing that scales with patch volume rather than with surface
    /// area.
    /// </para>
    ///
    /// <para>
    /// The first pass doubles as the emptiness test. A patch with no water in it produces no non-zero cell, and
    /// the water surface is then abandoned after one linear scan rather than after the whole reduction - which is
    /// the common case, since most chunks are dry.
    /// </para>
    /// </remarks>
    /// <param name="floorMask">For a fluid pass: the cells a fluid can lie on, which count as full where a partial
    /// cell of this surface's fluid lies directly on them. Null for the terrain pass.</param>
    private static float[] BuildField(TerrainPatch patch, byte[] includeMask, float[] destination, byte[] floorMask = null)
    {
      var width = patch.Width;
      var depth = patch.Depth;
      var cells = patch.CellCount;

      var accumulator = RentAccumulator(cells);

      // Masking here rather than in the reduction: the surface a block belongs to is a property of the block, and
      // asking about it once per cell instead of once per corner is eight times fewer lookups.
      var blocks = patch.Blocks;
      var occupancies = patch.Occupancies;
      var any = false;

      for (var i = 0; i < cells; i++)
      {
        var value = occupancies[i] & includeMask[blocks[i]];
        accumulator[i] = value;

        if (value != 0)
        {
          any = true;
        }
      }

      if (!any)
      {
        return null;
      }

      // Without this a fluid sheet thinner than a voxel never reaches the isolevel: each corner averages it with
      // the empty cell below, so a flood that has spread out thin is not drawn at all. The crossings this adds
      // lie against the ground, so they are backed and suppressed like any other bank. Only under a partial
      // cell: a full one reaches the isolevel by itself, and filling under it too would hang a one-voxel skirt
      // off every generated shoreline, whose last wet column stands beside a beach half a voxel lower.
      if (floorMask != null)
      {
        for (var i = 0; i < cells - 1; i++)
        {
          var above = i + 1;
          var hasThinFluidAbove = above % depth != 0 && includeMask[blocks[above]] != 0 && occupancies[above] != 255;

          if (accumulator[i] == 0 && hasThinFluidAbove && floorMask[blocks[i]] != 0)
          {
            accumulator[i] = 255;
          }
        }
      }

      // Pair along z, in place. Descending, so the value at z-1 is still the original when it is read.
      for (var column = 0; column < width * width; column++)
      {
        var start = column * depth;

        for (var pz = depth - 1; pz >= 1; pz--)
        {
          accumulator[start + pz] += accumulator[start + pz - 1];
        }

        // No z-1 exists here, so this corner has no meaning. Zeroed rather than left half-summed.
        accumulator[start] = 0;
      }

      // Pair along y, same trick one axis up.
      for (var py = width - 1; py >= 1; py--)
      {
        for (var px = 0; px < width; px++)
        {
          var here = (py * width + px) * depth;
          var under = ((py - 1) * width + px) * depth;

          for (var pz = 0; pz < depth; pz++)
          {
            accumulator[here + pz] += accumulator[under + pz];
          }
        }
      }

      Array.Clear(accumulator, 0, width * depth);

      // Pair along x, into the field itself. A separate destination, so the order does not matter here.
      var field = destination;
      Array.Clear(field, 0, cells);

      const float scale = 1.0f / (8.0f * 255.0f);

      for (var py = 1; py < width; py++)
      {
        for (var px = 1; px < width; px++)
        {
          var here = (py * width + px) * depth;
          var beside = (py * width + px - 1) * depth;

          for (var pz = 1; pz < depth; pz++)
          {
            field[here + pz] = (accumulator[here + pz] + accumulator[beside + pz]) * scale;
          }
        }
      }

      return field;
    }

    /// <summary>
    /// Scratch buffers, one set per thread.
    /// </summary>
    /// <remarks>
    /// A patch is a few hundred kilobytes of working set and a view volume is a hundred and twenty-one of them,
    /// twice over for the two surfaces - about ninety megabytes of garbage per login if each one allocates. Each
    /// worker meshes one chunk at a time, so a thread-local buffer that only ever grows is enough; no pool, no
    /// locking, and no return path to forget.
    /// </remarks>
    [ThreadStatic] private static int[] _accumulator;

    [ThreadStatic] private static float[] _field;

    /// <summary>The second field a fluid pass builds: itself plus the ground. See <see cref="Build"/>.</summary>
    [ThreadStatic] private static float[] _backing;

    [ThreadStatic] private static int[] _vertexAt;

    /// <summary>
    /// One accumulator per slot, reused for every vertex.
    /// </summary>
    /// <remarks>
    /// Sixteen ints. Thread-local for the same reason as the buffers above rather than for its size: it is filled
    /// by <c>AccumulateSurface</c> and read by <c>PackWeights</c>, so it outlives either of them and a
    /// <c>stackalloc</c> in one of them could not be it. The small fixed spans inside <c>AccumulateSurface</c>
    /// itself, which do not cross that boundary, are stack allocated.
    /// </remarks>
    [ThreadStatic] private static int[] _slotWeight;

    private static int[] RentAccumulator(int cells)
    {
      if (_accumulator == null || _accumulator.Length < cells)
      {
        _accumulator = new int[cells];
      }

      return _accumulator;
    }

    private static float[] RentField(int cells)
    {
      if (_field == null || _field.Length < cells)
      {
        _field = new float[cells];
      }

      return _field;
    }

    private static float[] RentBacking(int cells)
    {
      if (_backing == null || _backing.Length < cells)
      {
        _backing = new float[cells];
      }

      return _backing;
    }

    private static int[] RentVertexIndex(int cells)
    {
      if (_vertexAt == null || _vertexAt.Length < cells)
      {
        _vertexAt = new int[cells];
      }

      Array.Fill(_vertexAt, -1, 0, cells);

      return _vertexAt;
    }

    private static int[] RentSlotWeights()
    {
      _slotWeight ??= new int[BlockAppearance.Slots];

      Array.Clear(_slotWeight);

      return _slotWeight;
    }

    /// <returns>
    /// Whether a vertex was emitted. False when every crossing this cell had was backed by the ground, which
    /// leaves the cell with no free surface to put a vertex on.
    /// </returns>
    private static bool EmitVertex(
      TerrainPatch patch, float[] field, float[] corner, float[] backingCorner,
      int px, int py, int pz,
      byte[] includeMask, BlockAppearance appearance, float voxelSize,
      List<Vector3> vertices, List<Vector3> normals, List<Color> colours,
      List<byte>[] slotWeights)
    {
      float sumX = 0.0f, sumY = 0.0f, sumZ = 0.0f;
      var crossings = 0;

      for (var edge = 0; edge < 12; edge++)
      {
        var a = EdgeA[edge];
        var b = EdgeB[edge];

        var fa = corner[a];
        var fb = corner[b];

        if (fa >= Iso == fb >= Iso)
        {
          continue;
        }

        // The empty side of this crossing, and whether it is actually empty. Suppressed here as well as in
        // BuildQuads, and not as polish: a suppressed crossing left in the average drags the vertex sideways
        // and down toward a face that is never drawn, which is what made a shoreline read as a staircase.
        if (backingCorner != null && backingCorner[fa >= Iso ? b : a] >= Iso)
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
      vertices.Add(new Vector3(
        (voxelX + sumX * inverse) * voxelSize,
        (voxelZ + sumZ * inverse) * voxelSize,
        (voxelY + sumY * inverse) * voxelSize));

      // Gradient of the field across the cube. It points into the material, because occupancy is high inside, so
      // the outward normal is its negation.
      var gradientX = corner[1] + corner[3] + corner[5] + corner[7]
                      - (corner[0] + corner[2] + corner[4] + corner[6]);
      var gradientY = corner[2] + corner[3] + corner[6] + corner[7]
                      - (corner[0] + corner[1] + corner[4] + corner[5]);
      var gradientZ = corner[4] + corner[5] + corner[6] + corner[7]
                      - (corner[0] + corner[1] + corner[2] + corner[3]);

      var normal = new Vector3(-gradientX, -gradientZ, -gradientY);
      normals.Add(normal.LengthSquared() > 1e-12f ? normal.Normalized() : Vector3.Up);

      var weights = RentSlotWeights();
      var dominant = AccumulateSurface(patch, px, py, pz, includeMask, appearance, weights);

      // Terrain alone carries its slot in alpha; water and lava keep theirs for their own materials.
      colours.Add(appearance.SurfaceOf(dominant) == BlockAppearance.SurfaceKind.Terrain
        ? appearance.TintOf(dominant)
        : appearance.ColourOf(dominant));
      PackWeights(weights, appearance.SlotOf(dominant), slotWeights);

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
      TerrainPatch patch, int px, int py, int pz, byte[] includeMask, BlockAppearance appearance, int[] weights)
    {
      Span<byte> blocks = stackalloc byte[StencilLength];
      Span<int> scores = stackalloc int[StencilLength];

      var roofed = 0u;
      var exposed = false;

      for (var i = 0; i < StencilLength; i++)
      {
        var x = px + StencilX[i];
        var y = py + StencilY[i];
        var z = pz + StencilZ[i];

        var cell = IndexOf(patch, x, y, z);

        blocks[i] = cell < 0 ? (byte)VoxelChunk.AirBlockId : patch.BlockAt(cell);
        scores[i] = cell < 0 ? 0 : patch.RawOccupancyAt(cell) & includeMask[blocks[i]];

        if (i != StencilAbove && ScoreAt(patch, includeMask, x, y, z + 1) > 0)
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
        weights[(int)appearance.SlotOf(blocks[i])] += scores[i];

        if (scores[i] > bestScore)
        {
          bestScore = scores[i];
          best = blocks[i];
        }
      }

      return bestScore > 0 ? best : AccumulateBlurReach(patch, px, py, pz, includeMask, appearance, weights);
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
      TerrainPatch patch, int px, int py, int pz, byte[] includeMask, BlockAppearance appearance, int[] weights)
    {
      var best = (byte)VoxelChunk.AirBlockId;
      var bestScore = 0;

      for (var dz = -1; dz <= 1; dz++)
      for (var dy = -1; dy <= 1; dy++)
      for (var dx = -1; dx <= 1; dx++)
      {
        var cell = IndexOf(patch, px + dx, py + dy, pz + dz);
        if (cell < 0)
        {
          continue;
        }

        var block = patch.BlockAt(cell);
        var score = patch.RawOccupancyAt(cell) & includeMask[block];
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

    /// <summary>How much this cell contributes to this surface, or zero where it is outside the patch.</summary>
    private static int ScoreAt(TerrainPatch patch, byte[] includeMask, int x, int y, int z)
    {
      var cell = IndexOf(patch, x, y, z);

      return cell < 0 ? 0 : patch.RawOccupancyAt(cell) & includeMask[patch.BlockAt(cell)];
    }

    /// <summary>This cell's index within the patch, or <c>-1</c> if it lies outside it.</summary>
    /// <remarks>
    /// Outside reads as air rather than as a missing answer, which is what makes the roof test safe at the top of
    /// a column: a cell with nothing above it in the patch is treated as unburied, and unburied is the reading
    /// that keeps its material.
    /// </remarks>
    private static int IndexOf(TerrainPatch patch, int x, int y, int z) =>
      x < 0 || y < 0 || z < 0 || x >= patch.Width || y >= patch.Width || z >= patch.Depth
        ? -1
        : patch.PatchIndexOf(x, y, z);

    /// <summary>
    /// Scales the accumulated weights to bytes summing to exactly 255 and appends them to the two channels.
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
      int[] weights, BlockAppearance.SurfaceSlot dominant, List<byte>[] channels)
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

      for (var channel = 0; channel < channels.Length; channel++)
      {
        for (var lane = 0; lane < 4; lane++)
        {
          channels[channel].Add((byte)weights[channel * 4 + lane]);
        }
      }
    }

    /// <summary>
    /// Stitches the vertices into quads, one per lattice edge that crosses the surface.
    /// </summary>
    /// <remarks>
    /// The loop bounds are the seam contract. This chunk owns the lattice edges at local <c>[0, Size)</c> on each
    /// horizontal axis, so its neighbour owns the ones at <c>Size</c> - which are that neighbour's own zero. Every
    /// shared face is drawn once, by exactly one of the two chunks.
    ///
    /// <para>
    /// Winding is emitted counter-clockwise as seen from the empty side, in the server's right-handed Z-up frame.
    /// Mapping to Godot swaps two axes, which is a reflection and flips orientation, and Godot treats clockwise as
    /// front-facing - the two cancel, so the index order carries over unchanged. If terrain ever renders as
    /// backfaces, this comment and a reversal here are the place to look.
    /// </para>
    /// </remarks>
    private static List<int> BuildQuads(TerrainPatch patch, float[] field, float[] backing, int[] vertexAt)
    {
      var width = patch.Width;
      var depth = patch.Depth;

      var indices = new List<int>(8192);

      var lo = TerrainPatch.ApronLow;
      var hiX = lo + patch.Size - 1;
      var hiZ = depth - 2;

      var quad = new int[4];

      for (var py = lo; py <= hiX; py++)
      {
        for (var px = lo; px <= hiX; px++)
        {
          for (var pz = lo; pz <= hiZ; pz++)
          {
            var here = field[Lattice(width, depth, px, py, pz)];
            var insideHere = here >= Iso;

            // An edge along x. Its four cells are at cell x = px, straddling y and z - and the counter-clockwise
            // order for a face whose normal is +x runs (y-,z-), (y+,z-), (y+,z+), (y-,z+).
            if (insideHere != field[Lattice(width, depth, px + 1, py, pz)] >= Iso
                && !Backed(backing, width, depth, insideHere, px, py, pz, px + 1, py, pz))
            {
              quad[0] = vertexAt[((py - 1) * width + px) * depth + pz - 1];
              quad[1] = vertexAt[(py * width + px) * depth + pz - 1];
              quad[2] = vertexAt[(py * width + px) * depth + pz];
              quad[3] = vertexAt[((py - 1) * width + px) * depth + pz];

              Add(indices, quad, insideHere);
            }

            // Along y: normal +y, so the cyclic pair is (z, x).
            if (insideHere != field[Lattice(width, depth, px, py + 1, pz)] >= Iso
                && !Backed(backing, width, depth, insideHere, px, py, pz, px, py + 1, pz))
            {
              quad[0] = vertexAt[(py * width + px - 1) * depth + pz - 1];
              quad[1] = vertexAt[(py * width + px - 1) * depth + pz];
              quad[2] = vertexAt[(py * width + px) * depth + pz];
              quad[3] = vertexAt[(py * width + px) * depth + pz - 1];

              Add(indices, quad, insideHere);
            }

            // Along z: normal +z, so the cyclic pair is (x, y).
            if (insideHere != field[Lattice(width, depth, px, py, pz + 1)] >= Iso
                && !Backed(backing, width, depth, insideHere, px, py, pz, px, py, pz + 1))
            {
              quad[0] = vertexAt[((py - 1) * width + px - 1) * depth + pz];
              quad[1] = vertexAt[((py - 1) * width + px) * depth + pz];
              quad[2] = vertexAt[(py * width + px) * depth + pz];
              quad[3] = vertexAt[(py * width + px - 1) * depth + pz];

              Add(indices, quad, insideHere);
            }
          }
        }
      }

      return indices;
    }

    /// <summary>
    /// Whether the empty side of a crossing is filled by something else, so this face is not a free surface.
    /// </summary>
    /// <remarks>
    /// The same decision <see cref="EmitVertex"/> makes, and it has to be: the two agree by construction
    /// because both read the same lattice edge out of the same two fields. Every one of the four cells around
    /// a kept edge has that edge among its own twelve and computes this identically, so a kept edge always
    /// has its four vertices - which is the invariant <see cref="Add"/> relies on.
    /// </remarks>
    private static bool Backed(
      float[] backing, int width, int depth, bool insideHere,
      int ax, int ay, int az, int bx, int by, int bz)
    {
      if (backing == null)
      {
        return false;
      }

      // Whichever end is below the isosurface is the empty one.
      var lattice = insideHere
        ? Lattice(width, depth, bx, by, bz)
        : Lattice(width, depth, ax, ay, az);

      return backing[lattice] >= Iso;
    }

    private static void Add(List<int> indices, int[] quad, bool forward)
    {
      // Surface nets guarantees all four cells around a crossing edge have a crossing of their own, so a missing
      // vertex would mean the field and the mask disagree. Dropping the quad keeps a bug from becoming a crash.
      if (quad[0] < 0 || quad[1] < 0 || quad[2] < 0 || quad[3] < 0)
      {
        return;
      }

      if (forward)
      {
        indices.Add(quad[0]);
        indices.Add(quad[1]);
        indices.Add(quad[2]);

        indices.Add(quad[0]);
        indices.Add(quad[2]);
        indices.Add(quad[3]);
      }
      else
      {
        indices.Add(quad[0]);
        indices.Add(quad[3]);
        indices.Add(quad[2]);

        indices.Add(quad[0]);
        indices.Add(quad[2]);
        indices.Add(quad[1]);
      }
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
      var patch = TerrainPatch.Gather(source, key, wrap, appearance);
      var shore = patch == null ? null : ShoreField.Build(source, key, wrap, appearance);
      if (patch == null)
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

      var surfaces = new ChunkSurface[BlockAppearance.SurfaceKinds];
      var any = false;

      for (var kind = 0; kind < surfaces.Length; kind++)
      {
        if (!appearance.Occupies((BlockAppearance.SurfaceKind)kind))
        {
          continue;
        }

        surfaces[kind] = Build(
          patch, appearance.MaskOf((BlockAppearance.SurfaceKind)kind), appearance, voxelSize,
          (BlockAppearance.SurfaceKind)kind, shore);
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
