using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Draws one building piece on its own, and says where a piece's model goes.
  /// </summary>
  /// <remarks>
  /// A model stands unturned around the bottom centre of the piece's first cell, so turning it by the piece's yaw turns
  /// it the way <see cref="StructurePieces.Rasterize"/> turns its cells.
  /// </remarks>
  public static class StructurePieceVisual
  {
    public static Node3D Build(int kind, Material material, float voxelSize)
    {
      return new MeshInstance3D
      {
        Mesh = StructurePieceModels.MeshOf(StructurePieceModels.ModelOf(kind)),
        MaterialOverride = material,
        Scale = Vector3.One * voxelSize
      };
    }

    /// <summary>Where a piece's node goes: the bottom centre of its first cell, in Godot's axes and units.</summary>
    public static Transform3D TransformOf(long originX, long originY, long originZ, float yaw, float voxelSize)
    {
      var turns = StructurePieces.QuarterTurnsOf(yaw);
      var position = new Vector3(originX + 0.5f, originZ, originY + 0.5f) * voxelSize;

      return new Transform3D(new Basis(Vector3.Up, turns * Mathf.Pi / 2f), position);
    }
  }
}
