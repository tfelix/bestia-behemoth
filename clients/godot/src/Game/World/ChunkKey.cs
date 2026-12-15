using System;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// A chunk address, and the dictionary key the client stores chunks under.
  /// </summary>
  /// <remarks>
  /// Three signed ints, because <c>Z</c> is routinely negative: voxel index zero is sea level rather than a
  /// world floor, so everything below the waterline has a negative vertical index. The server's own folded
  /// <c>ChunkPos.key()</c> masks each axis to 21 unsigned bits and cannot express that, which is why it stays
  /// a cache key on that side and never appears on the wire.
  /// </remarks>
  public readonly struct ChunkKey : IEquatable<ChunkKey>
  {
    public int X { get; }
    public int Y { get; }
    public int Z { get; }

    public ChunkKey(int x, int y, int z)
    {
      X = x;
      Y = y;
      Z = z;
    }

    /// <summary>
    /// This chunk's horizontal column, which is <c>Z</c> zero by the server's own convention.
    /// </summary>
    /// <remarks>
    /// Some of what the server sends is about a column rather than a slab - a static entity batch, a ground
    /// overlay - and it addresses those as <c>ChunkPos(x, y, 0)</c>, because a column spans the whole vertical
    /// extent and no one slab index means anything for it. That is not interchangeable with a chunk address,
    /// and confusing the two is silent: a column key looked up in a slab-keyed map simply asks about slab
    /// zero, which is held only in the bottom 256 m of the world. This exists so the conversion is written
    /// down where it happens rather than implied by a literal <c>0</c>.
    /// </remarks>
    public ChunkKey Column => new(X, Y, 0);

    public static ChunkKey FromProto(global::Protocol.ChunkPos pos) => new(pos.X, pos.Y, pos.Z);

    public global::Protocol.ChunkPos ToProto() => new() { X = X, Y = Y, Z = Z };

    public bool Equals(ChunkKey other) => X == other.X && Y == other.Y && Z == other.Z;

    public override bool Equals(object obj) => obj is ChunkKey other && Equals(other);

    public override int GetHashCode() => HashCode.Combine(X, Y, Z);

    public override string ToString() => $"{X},{Y},{Z}";
  }
}
