using System;

namespace BestiaBehemothClient.Game.World.Blood
{
  /// <summary>One death's blood on the ground.</summary>
  /// <param name="NearZ">The voxel height the body stood at, or <see cref="UnknownHeight"/>.</param>
  /// <param name="BornSecond">The Bestia second it was spilled.</param>
  public readonly record struct BloodStain(long VoxelX, long VoxelY, int NearZ, long BornSecond)
  {
    /// <summary>For blood read off the server's levels, which are a map without heights.</summary>
    public const int UnknownHeight = int.MinValue;

    /// <summary>The same number on every client, so everybody sees the same stain.</summary>
    public int Seed => unchecked((int)(((uint)VoxelX * 73856093u ^ (uint)VoxelY * 19349663u) * 2654435761u >> 1));

    public bool IsWithin(int tiles, long voxelX, long voxelY) =>
      Math.Abs(VoxelX - voxelX) <= tiles && Math.Abs(VoxelY - voxelY) <= tiles;
  }

  /// <summary>Where the stains to draw come from.</summary>
  public interface IBloodStainSource
  {
    /// <summary>Every stain and its age: 0 just spilled, 1 gone.</summary>
    void ForEachStain(Action<BloodStain, double> visit);
  }
}
