using System;
using System.Collections.Generic;

namespace BestiaBehemothClient.Game.World.Mesh
{
  /// <summary>
  /// One chunk's cells plus a one-and-two-cell apron of its neighbours, copied flat so the mesher can index it
  /// without a single bounds test or neighbour lookup.
  /// </summary>
  /// <remarks>
  /// Surface nets needs a wider neighbourhood than it looks. A cell's eight corners are each the average of the
  /// eight cells meeting at them, so meshing cell <c>k</c> reads a 3x3x3 cell neighbourhood; and to tile without
  /// seams a chunk must also compute vertices for the cell just <i>outside</i> its own low edge. Working that
  /// out per read would put a chain of conditionals and a dictionary lookup in the innermost loop of the whole
  /// renderer. Gathering once instead costs a few contiguous copies and leaves the mesher reading a plain array.
  ///
  /// <para><b>Seam ownership.</b> A chunk owns the lattice edges at <c>[0, Size)</c> on each axis - so it draws
  /// the surface on its own low boundary and leaves the high one to its neighbour. That splits every shared face
  /// between exactly one of the two chunks: no gaps, and no two chunks emitting the same quad into the same place
  /// to fight over the depth buffer.
  /// </para>
  ///
  /// <para><b>A missing neighbour is extended, not treated as air.</b> Terrain appears as soon as a chunk
  /// decodes rather than waiting for a ring of neighbours, which matters on login. The cost is that a boundary
  /// with nothing beyond it reads as flat, so the mesh there is provisional -
  /// <see cref="MissingNeighbours"/> reports which positions would change it, and the renderer re-meshes when one
  /// arrives. Reading absent terrain as air instead would wrap every chunk at the edge of the streamed disc in a
  /// shell of cliff faces.
  /// </para>
  ///
  /// <para><b>Vertically as well as horizontally, and that is not symmetry for its own sake.</b> A chunk draws
  /// the surface at its own floor, so the slab below is a genuine input rather than a nicety - and over open sea
  /// it is the <i>only</i> input, because uniform water under uniform air has no interior boundary for either
  /// slab to find alone. An absent slab below that went unrecorded is therefore not a flat seam that nobody
  /// notices; it is a chunk of missing ocean that never repairs itself, because nothing tells the renderer to
  /// look again when the water arrives.
  /// </para>
  ///
  /// <para>
  /// A patch can be gathered into again and again and keeps its buffers, which is what the mesher does with one
  /// per thread: they are a few hundred kilobytes, and a login meshes hundreds of chunks.
  /// </para>
  /// </remarks>
  public sealed class TerrainPatch
  {
    /// <summary>
    /// Cells needed below the chunk's own low edge on each axis.
    /// </summary>
    /// <remarks>
    /// Two, not one. A quad on the lattice edge at zero is built from the vertices of the cells at <c>-1</c> and
    /// <c>0</c>, and the vertex for cell <c>-1</c> reads corners at lattice <c>-1</c>, which average in the cell
    /// at <c>-2</c>.
    /// </remarks>
    public const int ApronLow = 2;

    /// <summary>Cells needed above the chunk's own high edge: the corner at lattice <c>Size</c> averages it in.</summary>
    public const int ApronHigh = 1;

    private byte[] _blocks = Array.Empty<byte>();
    private byte[] _occupancy = Array.Empty<byte>();

    /// <summary>The occupancy boundaries, spread to every cell that can see one. What the fluid passes visit.</summary>
    /// <remarks>
    /// The ground is masked out of the fluid field, so the bed under a fluid is a genuine sign change for the
    /// fluid pass too, and drawing it there as well would put a translucent sheet on the opaque bed. That is not
    /// decided here: a mask says which cells a pass <i>visits</i>, and where the water is a voxel or two deep the
    /// cell carrying its top sheet <i>is</i> the cell carrying the bed. <see cref="SurfaceNets"/> asks it per
    /// lattice edge instead: a crossing is a free surface only if the empty side is empty of the ground too. See
    /// <see cref="BlockAppearance.BackedMaskOf"/>.
    /// </remarks>
    private ulong[] _active = Array.Empty<ulong>();

    /// <summary>The solid/fluid boundaries, which only the terrain pass draws.</summary>
    /// <remarks>See <see cref="ChunkBands.MaterialColumnMask"/> for why the two kinds are kept apart at all.</remarks>
    private ulong[] _material = Array.Empty<ulong>();

    /// <summary>Both kinds together. Only filled where the patch has a solid/fluid boundary, which most do not.</summary>
    private ulong[] _activeTerrain = Array.Empty<ulong>();

    private ulong[] _spread = Array.Empty<ulong>();
    private bool _anyMaterial;

    /// <summary>The 3x3x3 block of chunks being gathered from, indexed by <see cref="At"/>. Empty afterwards.</summary>
    private readonly VoxelChunk[] _chunks = new VoxelChunk[27];
    private readonly ChunkBands[] _bands = new ChunkBands[27];
    private readonly ChunkKey[] _keys = new ChunkKey[27];

    private readonly List<ChunkKey> _missing = new(4);

    /// <summary>Cells per horizontal axis, apron included.</summary>
    public int Width { get; private set; }

    /// <summary>Cells along the vertical axis, apron included. Contiguous in memory.</summary>
    public int Depth { get; private set; }

    /// <summary>Words per padded column in the masks.</summary>
    public int Words { get; private set; }

    /// <summary>The chunk this patch was gathered for.</summary>
    public ChunkKey Key { get; private set; }

    /// <summary>Chunk dimensions, repeated here so the mesher needs nothing else.</summary>
    public int Size { get; private set; }

    public int Height { get; private set; }

    /// <summary>Lowest lattice z, in chunk-local coordinates, whose quads this patch is responsible for.</summary>
    public int QuadZLo { get; private set; }

    /// <summary>
    /// Whether the terrain pass draws everything in the patch, which spares it the masking and the other passes the
    /// look: there is no fluid in it.
    /// </summary>
    public bool IsAllGround { get; private set; }

    /// <summary>
    /// Positions whose absence made part of this patch guesswork, so the renderer knows what to wait for.
    /// </summary>
    public ChunkKey[] MissingNeighbours { get; private set; } = Array.Empty<ChunkKey>();

    /// <summary>Every cell's block id, a column at a time with the vertical axis contiguous.</summary>
    public ReadOnlySpan<byte> Blocks => _blocks.AsSpan(0, CellCount);

    public ReadOnlySpan<byte> Occupancies => _occupancy.AsSpan(0, CellCount);

    /// <summary>Cells in the patch, apron included.</summary>
    public int CellCount => Width * Width * Depth;

    /// <summary>The cells of every padded column that can hold a piece of surface, one bit each by patch z.</summary>
    /// <remarks>
    /// Already spread across the 3x3 horizontal neighbourhood, because a cell's corners read its horizontal
    /// neighbours too - a cliff face is a crossing in a column whose own occupancy never changes.
    /// </remarks>
    /// <param name="drawsTheBed">
    /// Whether this pass is the one that draws the solid/fluid interface. True for the terrain pass, which has
    /// those cells added.
    /// </param>
    public ReadOnlySpan<ulong> ActiveMask(bool drawsTheBed) =>
      (drawsTheBed && _anyMaterial ? _activeTerrain : _active).AsSpan(0, Width * Width * Words);

    /// <summary>Converts a patch-z bit index back to a chunk-local cell index.</summary>
    public int LocalZOf(int patchZ) => patchZ + QuadZLo - ApronLow;

    /// <summary>
    /// Gathers the patch for one chunk, or returns <c>null</c> if the chunk cannot contain any surface.
    /// </summary>
    public static TerrainPatch Gather(
      IChunkSource source, ChunkKey key, ChunkWrap wrap, BlockAppearance appearance)
    {
      var patch = new TerrainPatch();

      return patch.TryGather(source, key, wrap, appearance) ? patch : null;
    }

    /// <summary>
    /// Gathers the patch for one chunk over whatever this one held, or returns false if the chunk cannot contain any
    /// surface.
    /// </summary>
    /// <remarks>
    /// The early return is what keeps a view volume cheap. A chunk with no interior run boundary is solid rock,
    /// open air or open water; the only surface it can carry is on its floor, and only if the chunk below
    /// disagrees with it. Most of the 121 chunks a player holds are exactly that chunk, and they cost one band
    /// lookup and one comparison pass each.
    ///
    /// <para>
    /// <b>False means "no surface given what is held", not "no surface".</b> When the slab below has not
    /// arrived the answer can flip once it does, so the caller has to record that dependency rather than take
    /// the emptiness as settled - see <see cref="SurfaceNets.Build"/>, which is where that debt is raised.
    /// </para>
    /// </remarks>
    public bool TryGather(IChunkSource source, ChunkKey key, ChunkWrap wrap, BlockAppearance appearance)
    {
      try
      {
        return Collect(source, key, wrap, appearance);
      }
      finally
      {
        // A patch outlives the chunks it was gathered from, and must not keep their voxels alive.
        Array.Clear(_chunks);
        Array.Clear(_bands);
      }
    }

    private bool Collect(IChunkSource source, ChunkKey key, ChunkWrap wrap, BlockAppearance appearance)
    {
      for (var dz = -1; dz <= 1; dz++)
      {
        for (var dy = -1; dy <= 1; dy++)
        {
          for (var dx = -1; dx <= 1; dx++)
          {
            // Recording the folded address matters as much as looking it up: MissingNeighbours is compared against
            // the keys the server sends, which are already canonical.
            var at = At(dx, dy, dz);
            _keys[at] = wrap.Normalise(new ChunkKey(key.X + dx, key.Y + dy, key.Z + dz));
            _chunks[at] = source.Get(_keys[at]);
            _bands[at] = source.BandsOf(_keys[at]);
          }
        }
      }

      var chunk = _chunks[At(0, 0, 0)];
      var bands = _bands[At(0, 0, 0)];

      if (chunk == null || bands == null)
      {
        return false;
      }

      var seamAtFloor = ChunkBands.SeamAtFloor(chunk, _chunks[At(0, 0, -1)], appearance);

      var lo = bands.IsUniform ? int.MaxValue : bands.MinActiveZ;
      var hi = bands.IsUniform ? -1 : bands.MaxActiveZ;

      if (seamAtFloor)
      {
        // The lattice edge at the chunk's floor is this chunk's to draw, and its quads are built from the cells
        // at -1 and 0. Cell 0 is the lowest one that can carry a vertex for it.
        lo = Math.Min(lo, 0);
        hi = Math.Max(hi, 0);
      }

      if (hi < 0)
      {
        return false;
      }

      // A cliff on a shared boundary is a crossing in a column whose own occupancy is constant, so a neighbour's
      // bands can widen the range this chunk has to gather. Only the eight horizontal neighbours here: a vertical
      // one contributes through the floor seam above instead. That is about the *range* to gather - the vertical
      // neighbours still have to be reported as dependencies, which GatherColumns does as it crosses into them.
      for (var dy = -1; dy <= 1; dy++)
      {
        for (var dx = -1; dx <= 1; dx++)
        {
          var neighbour = _bands[At(dx, dy, 0)];
          if ((dx == 0 && dy == 0) || neighbour == null || neighbour.IsUniform)
          {
            continue;
          }

          lo = Math.Min(lo, neighbour.MinActiveZ);
          hi = Math.Max(hi, neighbour.MaxActiveZ);
        }
      }

      var quadZLo = Math.Max(0, lo);
      var quadZHi = Math.Min(chunk.Height - 1, hi);

      if (quadZHi < quadZLo)
      {
        return false;
      }

      Key = key;
      Size = chunk.Size;
      Height = chunk.Height;
      QuadZLo = quadZLo;
      Width = Size + ApronLow + ApronHigh;
      Depth = quadZHi - quadZLo + 1 + ApronLow + ApronHigh;
      Words = (Depth + 63) / 64;

      Fill(quadZHi, seamAtFloor, appearance);

      return true;
    }

    private void Fill(int quadZHi, bool seamAtFloor, BlockAppearance appearance)
    {
      var maskWords = Width * Width * Words;
      Grow(ref _blocks, CellCount);
      Grow(ref _occupancy, CellCount);
      Grow(ref _active, maskWords);
      Grow(ref _material, maskWords);
      Grow(ref _spread, maskWords);
      Array.Clear(_material, 0, maskWords);
      _missing.Clear();

      _anyMaterial = GatherColumns(quadZHi, seamAtFloor);
      MissingNeighbours = _missing.ToArray();

      IsAllGround = !Blocks.ContainsAny(appearance.NotGround);
      if (!IsAllGround)
      {
        _anyMaterial |= MarkLateralMaterialFaces(appearance);
      }

      MarkEdgeFaces();
      Dilate(_active);

      if (!_anyMaterial)
      {
        return;
      }

      Dilate(_material);
      Grow(ref _activeTerrain, maskWords);
      for (var i = 0; i < maskWords; i++)
      {
        _activeTerrain[i] = _active[i] | _material[i];
      }
    }

    private static void Grow<T>(ref T[] buffer, int length)
    {
      if (buffer.Length < length)
      {
        buffer = new T[length];
      }
    }

    private static int At(int dx, int dy, int dz) => (dz + 1) * 9 + (dy + 1) * 3 + dx + 1;

    /// <summary>
    /// Copies every padded column's cells and its active bits, crossing into the neighbours and the slabs above and
    /// below as needed.
    /// </summary>
    /// <remarks>
    /// Contiguous copies rather than a loop of reads, because the vertical axis is contiguous in a chunk.
    ///
    /// <para>
    /// Cells outside the chunk's own vertical range are marked active unconditionally. They are at most three cell
    /// layers of the whole patch, and the bands of the chunk they really belong to are in different local
    /// coordinates - paying for the conversion would cost more than checking a handful of cells that turn out to be
    /// uniform.
    /// </para>
    ///
    /// <para>
    /// <paramref name="seamAtFloor"/> marks cell zero regardless of the bands, and that is not a refinement. A
    /// chunk's bands only know about boundaries inside it, so a chunk of air over a chunk of rock has no marked
    /// cell anywhere even though the surface between them is this chunk's to draw. Sea level is voxel zero, which
    /// is a chunk floor, so that is where a coastal plain lives rather than being a corner case.
    /// </para>
    /// </remarks>
    /// <returns>Whether any column has a solid/fluid boundary.</returns>
    private bool GatherColumns(int quadZHi, bool seamAtFloor)
    {
      // Patch z zero is this chunk-local z. The strip starts in the slab below where that is negative and ends in
      // the one above where it runs past the top.
      var shift = QuadZLo - ApronLow;
      var under = Math.Max(0, -shift);
      var over = Math.Max(0, quadZHi + ApronHigh - (Height - 1));
      var own = Depth - under - over;

      // Which bits of a column the bands decide, and which are active whatever they say.
      Span<ulong> scanned = stackalloc ulong[Words];
      Span<ulong> always = stackalloc ulong[Words];
      scanned.Clear();
      always.Clear();
      for (var pz = 0; pz < Depth; pz++)
      {
        var bit = 1UL << (pz & 63);
        var isOwn = pz >= under && pz < under + own;

        if (isOwn)
        {
          scanned[pz >> 6] |= bit;
        }

        if (!isOwn || (seamAtFloor && pz + shift == 0))
        {
          always[pz >> 6] |= bit;
        }
      }

      var anyMaterial = false;
      for (var py = 0; py < Width; py++)
      {
        for (var px = 0; px < Width; px++)
        {
          var (dx, localX) = Split(px - ApronLow);
          var (dy, localY) = Split(py - ApronLow);

          // A horizontal neighbour that is not held at all: read this chunk's own edge column instead, which
          // continues the terrain flat rather than cutting it off with a cliff into nothing.
          if (_chunks[At(dx, dy, 0)] == null)
          {
            Miss(_keys[At(dx, dy, 0)]);
            dx = 0;
            dy = 0;
            localX = Math.Clamp(px - ApronLow, 0, Size - 1);
            localY = Math.Clamp(py - ApronLow, 0, Size - 1);
          }

          var column = (localY * Size + localX) * Height;
          var strip = (py * Width + px) * Depth;

          Copy(_chunks[At(dx, dy, 0)], column + shift + under, strip + under, own);

          // A strip that crosses into a slab that is not held extends its outermost known cell. Below the streamed
          // slab that keeps rock reading as rock instead of growing a floor; above it, air stays air. The patch is
          // provisional then, exactly as with an absent horizontal neighbour, and it has to be said out loud for
          // the same reason. It is not a rare case: a surface on a chunk floor is drawn from the two slabs
          // together, and the sea is uniform water under uniform air, so the waterline is nothing *but* this case.
          if (under > 0 && !TryCopy(At(dx, dy, -1), column + Height - under, strip, under))
          {
            Extend(strip + under, strip, under);
          }

          if (over > 0 && !TryCopy(At(dx, dy, 1), column, strip + under + own, over))
          {
            Extend(strip + under + own - 1, strip + under + own, over);
          }

          anyMaterial |= GatherMask(_bands[At(dx, dy, 0)], localX, localY, py * Width + px, shift, scanned, always);
        }
      }

      return anyMaterial;
    }

    /// <summary>Which of the three chunks along an axis a padded offset falls in, and where in it.</summary>
    private (int Chunk, int Local) Split(int offset) =>
      offset < 0 ? (-1, offset + Size) : offset >= Size ? (1, offset - Size) : (0, offset);

    private void Miss(ChunkKey key)
    {
      if (!_missing.Contains(key))
      {
        _missing.Add(key);
      }
    }

    private void Copy(VoxelChunk from, int offset, int to, int length)
    {
      from.Blocks.AsSpan(offset, length).CopyTo(_blocks.AsSpan(to));
      from.Occupancy.AsSpan(offset, length).CopyTo(_occupancy.AsSpan(to));
    }

    private bool TryCopy(int neighbour, int offset, int to, int length)
    {
      if (_chunks[neighbour] == null)
      {
        Miss(_keys[neighbour]);
        return false;
      }

      Copy(_chunks[neighbour], offset, to, length);
      return true;
    }

    private void Extend(int cell, int to, int length)
    {
      _blocks.AsSpan(to, length).Fill(_blocks[cell]);
      _occupancy.AsSpan(to, length).Fill(_occupancy[cell]);
    }

    /// <summary>Copies one column's active bits into patch coordinates.</summary>
    /// <returns>Whether the column has a solid/fluid boundary in the patch.</returns>
    private bool GatherMask(
      ChunkBands bands, int localX, int localY, int column, int shift,
      ReadOnlySpan<ulong> scanned, ReadOnlySpan<ulong> always)
    {
      var active = _active.AsSpan(column * Words, Words);

      if (bands == null)
      {
        // With no scan to consult, no cell can be ruled out.
        for (var word = 0; word < Words; word++)
        {
          active[word] = scanned[word] | always[word];
        }

        return false;
      }

      var occupancyMask = bands.ColumnMask(localX, localY);
      for (var word = 0; word < Words; word++)
      {
        active[word] = (WordAt(occupancyMask, word * 64 + shift) & scanned[word]) | always[word];
      }

      var materialMask = bands.MaterialColumnMask(localX, localY);
      if (materialMask.IsEmpty)
      {
        return false;
      }

      var any = 0UL;
      var material = _material.AsSpan(column * Words, Words);
      for (var word = 0; word < Words; word++)
      {
        material[word] = WordAt(materialMask, word * 64 + shift) & scanned[word];
        any |= material[word];
      }

      return any != 0;
    }

    /// <summary>
    /// The 64 bits of a mask from <paramref name="bit"/> on, which may start before the mask or end after it.
    /// </summary>
    private static ulong WordAt(ReadOnlySpan<ulong> mask, int bit)
    {
      if (bit < 0)
      {
        return mask[0] << -bit;
      }

      var word = bit >> 6;
      var offset = bit & 63;
      var value = word < mask.Length ? mask[word] >> offset : 0;

      return offset != 0 && word + 1 < mask.Length ? value | (mask[word + 1] << (64 - offset)) : value;
    }

    /// <summary>
    /// Records every cell that meets a different surface kind sideways, so the terrain pass can reach it.
    /// </summary>
    /// <remarks>
    /// <b>The submerged bank was never meshed at all, and this is where that is fixed.</b>
    /// <see cref="ChunkBands"/> finds material boundaries by walking each column vertically, so for a river it
    /// records the bed and the waterline and nothing in between; its horizontal pass compares <i>occupancy</i>,
    /// and the materialiser fills ground and fluid alike to 255, so two columns either side of a bank agree
    /// over the whole submerged span and disagree only above the waterline. The cells between therefore
    /// entered neither mask, the terrain pass never visited them, and the only geometry standing at a river's
    /// edge was the water's own side wall - with nothing opaque behind it, which is why the depth fade read it
    /// as a hard dark slab hanging in the air.
    ///
    /// <para>
    /// Done here rather than in <see cref="ChunkBands"/>, which is where it would otherwise belong. Bands see
    /// one chunk: their loops stop at <c>x + 1 &lt; size</c> and the class says outright that only boundaries
    /// inside the chunk are recorded. A lateral interface falling on a chunk's own edge - water in one, rock in
    /// the next - would be recorded by neither, and unlike the occupancy case there is no vertical run boundary
    /// at those z to cover for it. That is a one-cell gap in the bank every 32 m. A patch has already gathered
    /// its neighbours into its apron by the time this runs, so here the interface is simply visible.
    /// </para>
    ///
    /// <para>
    /// A missing neighbour invents nothing: the gather clamps the apron column to this chunk's own edge column
    /// and extends the outermost known cell vertically, so an apron cell holds the same block id as the cell it
    /// mirrors and the comparison finds no difference. The same argument the occupancy mask already rests on.
    /// </para>
    ///
    /// <para>
    /// Only the near cell of each pair is marked, and only <c>pz ± 1</c> around it: <see cref="Dilate"/> spreads
    /// every column's bits into its whole 3x3 horizontal neighbourhood afterwards, which covers the far cell and
    /// the perpendicular row for free.
    /// </para>
    ///
    /// <para>
    /// Both sides must hold material. A material/air step is the fluid's own free face and belongs in the
    /// occupancy mask, which already carries it.
    /// </para>
    /// </remarks>
    /// <returns>Whether there was any.</returns>
    private bool MarkLateralMaterialFaces(BlockAppearance appearance)
    {
      // Zero for air, else one more than the surface the material is drawn into.
      Span<byte> kinds = stackalloc byte[BlockAppearance.Ids];
      for (var id = 1; id < kinds.Length; id++)
      {
        kinds[id] = (byte)(appearance.SurfaceOf((byte)id) + 1);
      }

      kinds[VoxelChunk.AirBlockId] = 0;

      var any = false;
      for (var py = 0; py < Width; py++)
      {
        for (var px = 0; px < Width; px++)
        {
          var column = py * Width + px;

          if (px + 1 < Width)
          {
            any |= MarkWhereMaterialsDiffer(column, column + 1, kinds);
          }

          if (py + 1 < Width)
          {
            any |= MarkWhereMaterialsDiffer(column, column + Width, kinds);
          }
        }
      }

      return any;
    }

    private bool MarkWhereMaterialsDiffer(int column, int beside, ReadOnlySpan<byte> kinds)
    {
      var here = _blocks.AsSpan(column * Depth, Depth);
      var there = _blocks.AsSpan(beside * Depth, Depth);

      var any = false;
      var pz = 0;
      while (true)
      {
        pz += here[pz..].CommonPrefixLength(there[pz..]);
        if (pz >= Depth)
        {
          return any;
        }

        var mine = kinds[here[pz]];
        var other = kinds[there[pz]];
        if (mine != other && mine != 0 && other != 0)
        {
          MarkAround(_material, column, pz);
          any = true;
        }

        pz++;
      }
    }

    /// <summary>
    /// Marks the cells where two columns on either side of one of this chunk's edges disagree.
    /// </summary>
    /// <remarks>
    /// <see cref="ChunkBands"/> compares only columns inside one chunk, so a cliff face lying exactly on a chunk edge
    /// - rock in the last row of one chunk, open ground in the first row of the next - is marked by neither. Only
    /// where a step beside it happened to dilate over it was it meshed; everywhere else it was a hole through the
    /// cliff into the void. The patch holds both sides in its apron, so here the face is simply visible.
    /// </remarks>
    private void MarkEdgeFaces()
    {
      for (var edge = 0; edge < 2; edge++)
      {
        // The last column before the edge; the first one past it is the next.
        var near = edge == 0 ? ApronLow - 1 : ApronLow + Size - 1;

        for (var along = 0; along < Width; along++)
        {
          MarkWhereOccupancyDiffers(along * Width + near, along * Width + near + 1);
          MarkWhereOccupancyDiffers(near * Width + along, (near + 1) * Width + along);
        }
      }
    }

    private void MarkWhereOccupancyDiffers(int a, int b)
    {
      var here = _occupancy.AsSpan(a * Depth, Depth);
      var there = _occupancy.AsSpan(b * Depth, Depth);

      var pz = 0;
      while (true)
      {
        pz += here[pz..].CommonPrefixLength(there[pz..]);
        if (pz >= Depth)
        {
          return;
        }

        MarkAround(_active, a, pz);
        MarkAround(_active, b, pz);
        pz++;
      }
    }

    /// <summary>Sets a column's bit and the one either side of it, mirroring <c>ChunkBands.Reach</c>.</summary>
    private void MarkAround(ulong[] mask, int column, int pz)
    {
      var lo = Math.Max(0, pz - 1);
      var hi = Math.Min(Depth - 1, pz + 1);

      for (var z = lo; z <= hi; z++)
      {
        mask[column * Words + (z >> 6)] |= 1UL << (z & 63);
      }
    }

    /// <summary>
    /// Spreads each column's active bits into its eight horizontal neighbours.
    /// </summary>
    /// <remarks>
    /// A cell's corners average in the cells diagonally beside it, so a crossing can appear in a column whose own
    /// occupancy never changes - which is exactly what a cliff face is. Without this the vertical faces of every
    /// step in the terrain would be missing. Along x and then along y, which reaches the diagonals in two steps.
    /// </remarks>
    private void Dilate(ulong[] mask)
    {
      var row = Width * Words;

      for (var py = 0; py < Width; py++)
      {
        for (var px = 0; px < Width; px++)
        {
          for (var word = 0; word < Words; word++)
          {
            var i = py * row + px * Words + word;
            var bits = mask[i];

            if (px > 0)
            {
              bits |= mask[i - Words];
            }

            if (px + 1 < Width)
            {
              bits |= mask[i + Words];
            }

            _spread[i] = bits;
          }
        }
      }

      for (var i = 0; i < Width * row; i++)
      {
        var bits = _spread[i];

        if (i >= row)
        {
          bits |= _spread[i - row];
        }

        if (i + row < Width * row)
        {
          bits |= _spread[i + row];
        }

        mask[i] = bits;
      }
    }
  }
}
