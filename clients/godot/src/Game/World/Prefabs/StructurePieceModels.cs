using System.Collections.Generic;
using BestiaBehemothClient.Game.World.Mesh;
using Godot;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// The building pieces' models and the one material they and the pitched roofs share, so a street of houses is a few
  /// draws and one call cuts the storeys above the player out of all of it.
  /// </summary>
  /// <remarks><c>tools/client/build_structure_pieces.py</c> builds the models and the textures.</remarks>
  public static class StructurePieceModels
  {
    private const string Folder = "res://Game/World/Prefabs/Pieces/";

    private const string Models = Folder + "structure_pieces.glb";
    private const string Albedo = Folder + "structure_pieces_albedo.webp";
    private const string Normal = Folder + "structure_pieces_normal.webp";
    private const string PieceShader = "res://Game/World/Prefabs/structure_piece.gdshader";

    /// <summary>Everything the first piece needs loaded, for loading it ahead of that piece.</summary>
    public static readonly string[] Resources = { Models, Albedo, Normal, PieceShader };

    public const string Wall = "wall";
    public const string WindowedWall = "wall_window";
    public const string Doorway = "doorway";
    public const string ShutDoorway = "doorway_shut";
    public const string Floor = "floor";
    public const string Stairs = "stairs";
    public const string Roof = "roof";

    /// <summary>Stands where walls meet or end; see <see cref="WallPosts"/>.</summary>
    public const string Post = "post";

    // Plaster, wood, brick, tiles, glass: the layer order of build_structure_pieces.py.
    private static readonly float[] LayerRoughness = { 0.95f, 0.8f, 0.9f, 0.75f, 0.2f };

    private static Dictionary<string, Godot.Mesh> _meshes;
    private static ShaderMaterial _material;

    public static ShaderMaterial Material => _material ??= NewMaterial();

    public static Godot.Mesh MeshOf(string model) => (_meshes ??= LoadMeshes())[model];

    /// <summary>The model a piece is drawn with.</summary>
    /// <param name="variant">Which of a kind's looks: <see cref="PrefabCatalogue"/> names them.</param>
    public static string ModelOf(int kind, int variant = 0) => kind switch
    {
      StructurePieces.Wall => variant == PrefabCatalogue.WindowVariant ? WindowedWall : Wall,
      StructurePieces.Floor => Floor,
      StructurePieces.Stairs => Stairs,
      StructurePieces.Doorway => variant == PrefabCatalogue.ShutVariant ? ShutDoorway : Doorway,
      _ => Roof
    };

    private static ShaderMaterial NewMaterial()
    {
      var material = new ShaderMaterial { Shader = GD.Load<Shader>(PieceShader) };
      material.SetShaderParameter("layered", true);
      material.SetShaderParameter("layer_roughness", LayerRoughness);
      material.SetShaderParameter("albedo_layers", GD.Load<TextureLayered>(Albedo));
      material.SetShaderParameter("normal_layers", GD.Load<TextureLayered>(Normal));

      return material;
    }

    private static Dictionary<string, Godot.Mesh> LoadMeshes()
    {
      var meshes = new Dictionary<string, Godot.Mesh>();
      var models = GD.Load<PackedScene>(Models).Instantiate();
      foreach (var child in models.GetChildren())
      {
        if (child is MeshInstance3D model)
        {
          meshes[model.Name] = model.Mesh;
        }
      }

      models.Free();
      return meshes;
    }
  }
}
