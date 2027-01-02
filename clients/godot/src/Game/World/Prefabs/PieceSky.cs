using BestiaBehemothClient.Game.World.Mesh;
using Godot;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// Which parts of a building piece stand in the open: a house gets wet and snowy outside and stays dry inside.
  /// </summary>
  public static class PieceSky
  {
    /// <summary>A piece is split in four around its middle, <c>quarter_of</c> in build_structure_pieces.py.</summary>
    public const int Quarters = 4;

    /// <summary>A share of 1 for each quarter under the open sky and 0 for each under a roof.</summary>
    /// <param name="cells">What is built, or null to leave everything in the open.</param>
    /// <param name="placed">Where the model stands, in Godot's units and before it is scaled to the voxels.</param>
    public static Color Of(StructureCells cells, string model, Transform3D placed, float voxelSize)
    {
      var sky = new Color(1f, 1f, 1f);
      for (var quarter = 0; cells != null && quarter < Quarters; quarter++)
      {
        var at = placed * (CellOfQuarter(model, quarter) * voxelSize) / voxelSize;
        if (cells.HasRoofOver(Mathf.FloorToInt(at.X), Mathf.FloorToInt(at.Z), Mathf.RoundToInt(at.Y)))
        {
          sky[quarter] = 0f;
        }
      }

      return sky;
    }

    /// <summary>A place in the cell a quarter of the model lies in or faces, in voxels from the model's origin.</summary>
    private static Vector3 CellOfQuarter(string model, int quarter)
    {
      var (x, z) = (quarter & 1, quarter >> 1);
      return model switch
      {
        // Around the corner between four cells.
        StructurePieceModels.Post => new Vector3(x - 0.5f, 0f, z - 0.5f),
        // From higher up, or the top steps would be a roof over the lower half of the flight.
        StructurePieceModels.Stairs => new Vector3(1f + 3f * x, 1f, 0f),
        _ => new Vector3(x, 0f, z)
      };
    }
  }
}
