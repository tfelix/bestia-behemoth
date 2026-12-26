using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Builds the art for <b>one</b> prop of a given <c>StaticEntityKind</c>.
  /// </summary>
  /// <remarks>
  /// The single-instance counterpart to <see cref="StaticEntityRenderer"/>, which draws the same catalogue
  /// but in per-chunk <c>MultiMesh</c> batches. The two cannot share code: everything in the renderer is
  /// shaped by batching - instance slots, per-column meshes, a shared material per kind - and none of that
  /// applies to a lone entity that needs its own material to fade.
  ///
  /// <para>
  /// Instance methods on a RefCounted rather than a static helper, because <see cref="PropAppearance"/> is a
  /// static C# class and GDScript cannot reach one. Resolving the ordinals on this side is the same choice
  /// <c>CraftableRecipesSMSG</c> makes, and for the same reason.
  /// </para>
  /// </remarks>
  public partial class PropVisualBuilder : RefCounted
  {
    /// <summary>The art for one prop of <paramref name="kind"/>, standing on y = 0.</summary>
    public Node3D Build(int kind)
    {
      var appearance = PropAppearance.Of(kind);

      // No prop id here, so a scene kind gets its first variant.
      if (appearance.HasScene)
      {
        return ResourceLoader.Load<PackedScene>(appearance.Scenes[0].Path).Instantiate<Node3D>();
      }

      var instance = new MeshInstance3D { Mesh = MeshFor(appearance) };

      // A BoxMesh is centred on its own origin, so a box drawn at ground level would be half underground -
      // the same lift StaticEntityRenderer applies to its placeholder instances.
      if (!appearance.HasMesh)
      {
        instance.Position = new Vector3(0f, HeightOf(appearance) * 0.5f, 0f);
      }

      return instance;
    }

    /// <summary>
    /// The art for one prop of <paramref name="kind"/>, drawn as something part-built.
    /// </summary>
    /// <remarks>
    /// Used for both halves of placing a thing: the ghost that follows the cursor, which stays at progress 0,
    /// and the construction site itself, whose progress the server drives. One method so the two cannot drift
    /// into looking like different objects.
    /// <para>
    /// The shader needs the mesh's vertical extent, which it cannot see for itself, so it is read off the AABB
    /// here. A model counts as its one mesh; a scene of several keeps its own materials - no buildable kind is one.
    /// </para>
    /// </remarks>
    public Node3D BuildConstruction(int kind)
    {
      if (Mesh.StructurePieces.IsPiece(kind))
      {
        return BuildPieceGhost(kind);
      }

      var node = OnlyMeshOf(Build(kind));

      if (node is not MeshInstance3D instance || instance.Mesh == null)
      {
        return node;
      }

      var bounds = instance.Mesh.GetAabb();
      var material = new ShaderMaterial { Shader = ResourceLoader.Load<Shader>(ConstructionShaderPath) };

      material.SetShaderParameter("y_min", bounds.Position.Y);
      material.SetShaderParameter("y_span", bounds.Size.Y);
      material.SetShaderParameter("built_color", PropAppearance.Of(kind).PlaceholderColour);
      material.SetShaderParameter("built_glow", PropAppearance.Of(kind).PlaceholderGlow);
      material.SetShaderParameter("progress", 0f);

      instance.MaterialOverride = material;

      return node;
    }

    /// <summary>An imported model's single mesh without the scene around it, or the art itself.</summary>
    private static Node3D OnlyMeshOf(Node3D art)
    {
      var meshes = art.FindChildren("*", nameof(MeshInstance3D), true, false);
      if (art is MeshInstance3D || meshes.Count != 1)
      {
        return art;
      }

      var model = (MeshInstance3D)meshes[0];
      var instance = new MeshInstance3D { Mesh = model.Mesh, Transform = TransformRelativeTo(art, model) };
      art.Free();
      return instance;
    }

    /// <summary>
    /// A see-through building piece to place, standing around the bottom centre of its first cell.
    /// </summary>
    /// <remarks>Its one material is kept as the <c>piece_material</c> meta, so the placement can tint it.</remarks>
    private static Node3D BuildPieceGhost(int kind)
    {
      var material = new StandardMaterial3D
      {
        AlbedoColor = PieceGhostColour,
        Transparency = BaseMaterial3D.TransparencyEnum.Alpha,
        ShadingMode = BaseMaterial3D.ShadingModeEnum.Unshaded
      };
      var node = StructurePieceVisual.Build(kind, material, (float)WorldLayout.VoxelSizeMetres);
      node.SetMeta("piece_material", material);

      return node;
    }

    private static readonly Color PieceGhostColour = new(0.4f, 0.9f, 0.4f, 0.5f);

    /// <summary>
    /// The <c>StaticEntityKind</c> ordinal of a station a player can build, or -1 for a name this client does
    /// not know.
    /// </summary>
    /// <remarks>
    /// Hand-mirrored, like everything else about that enum on this side - see <see cref="PropAppearance"/>'s
    /// note on why there is no handshake for it. Here rather than in GDScript so a client spells a kind in
    /// exactly one place, and checked against the table below so a drifted ordinal is an error in the log
    /// rather than a magenta box in the world.
    /// </remarks>
    public int KindByName(string name)
    {
      var ordinal = name switch
      {
        "WORKBENCH" => 22,
        "FURNACE" => 23,
        "FORGE" => 24,
        "MANA_CIRCLE" => 57,
        "CHEST" => 58,
        "THEODOLITE" => 59,
        "POST_OFFICE" => 67,
        "BREEDING_FARM" => 69,
        "INCUBATOR" => 70,
        "MINING_SHAFT" => 71,
        "TANNING_RACK" => 75,
        "LOOM" => 76,
        "GLASS_FURNACE" => 77,
        "GLASSBLOWING_BENCH" => 78,
        "ALCHEMY_LABORATORY" => 86,
        "GEM_CUT_STATION" => 87,
        "TRANSMUTATION_WORKBENCH" => 88,
        "BESTIA_CENTER" => 92,
        "CARVING_TABLE" => 93,
        "INN" => 102,
        "OBSERVATION_OUTPOST" => 104,
        "TEMPLE_SITE" => 107,
        "MINT" => 105,
        "MANA_HARVESTER" => 110,
        "ENCHANTMENT_ALTAR" => 111,
        "STRUCTURE_WALL" => Mesh.StructurePieces.Wall,
        "STRUCTURE_FLOOR" => Mesh.StructurePieces.Floor,
        "STRUCTURE_STAIRS" => Mesh.StructurePieces.Stairs,
        "STRUCTURE_DOORWAY" => Mesh.StructurePieces.Doorway,
        "STRUCTURE_ROOF" => Mesh.StructurePieces.Roof,
        _ => -1
      };

      if (ordinal < 0)
      {
        GD.PushError($"PropVisualBuilder: no buildable kind named {name}");
        return ordinal;
      }

      // Every buildable kind carries a StructureHeight and few others do, which makes this a real check on the number
      // above rather than a restatement of it.
      if (!Mesh.StructurePieces.IsPiece(ordinal) && PropAppearance.Of(ordinal).StructureHeight <= 0f)
      {
        GD.PushError($"PropVisualBuilder: ordinal {ordinal} is not a buildable kind; StaticEntityKind has drifted");
      }

      return ordinal;
    }

    /// <summary>The box a click target for this kind should cover, in metres.</summary>
    public Vector3 PickSize(int kind)
    {
      var appearance = PropAppearance.Of(kind);
      var width = Mathf.Max(appearance.PlaceholderWidth, MinPickWidth);

      return new Vector3(width, HeightOf(appearance), width);
    }

    /// <summary>
    /// The box a click on <paramref name="art"/> should cover, measured off its meshes, so a designer's scene needs no
    /// collision of its own. From the scene's origin, which stands on the ground, to its top.
    /// </summary>
    public Vector3 PickSizeOf(Node3D art)
    {
      var visuals = art.FindChildren("*", nameof(VisualInstance3D), true, false).OfType<VisualInstance3D>().ToList();
      if (art is VisualInstance3D root)
      {
        visuals.Add(root);
      }

      if (visuals.Count == 0)
      {
        return new Vector3(MinPickWidth, MinPickWidth, MinPickWidth);
      }

      var bounds = visuals
        .Select(visual => TransformRelativeTo(art, visual) * visual.GetAabb())
        .Aggregate((merged, next) => merged.Merge(next));

      return new Vector3(
        Mathf.Max(bounds.Size.X, MinPickWidth),
        Mathf.Max(bounds.End.Y, MinPickWidth),
        Mathf.Max(bounds.Size.Z, MinPickWidth)
      );
    }

    /// <summary>Whether this kind is drawn from a scene rather than a mesh or a placeholder box.</summary>
    public bool HasScene(int kind)
    {
      return PropAppearance.Of(kind).HasScene;
    }

    /// <summary>The scene an entity of this kind is drawn as in place of the shared one, or empty. See <see cref="PropAppearance.Kind.VisualScene"/>.</summary>
    public string VisualScenePath(int kind)
    {
      return PropAppearance.Of(kind).VisualScene ?? "";
    }

    private static Transform3D TransformRelativeTo(Node3D ancestor, Node3D node)
    {
      var transform = Transform3D.Identity;
      for (var current = node; current != ancestor && current != null; current = current.GetParent() as Node3D)
      {
        transform = current.Transform * transform;
      }

      return transform;
    }

    /// <summary>Whether this kind is one of the points of interest: a standing stone, an obelisk, a lost grave.</summary>
    public bool IsPointOfInterest(int kind)
    {
      return PropAppearance.IsPointOfInterest(kind);
    }

    /// <summary>What a click on this kind does, as <see cref="PropAppearance.ActionName"/> spells it.</summary>
    public string ActionName(int kind)
    {
      return PropAppearance.ActionName(PropAppearance.Of(kind).Action);
    }

    /// <summary>How tall this kind stands, in metres.</summary>
    public float Height(int kind)
    {
      return HeightOf(PropAppearance.Of(kind));
    }

    private static Godot.Mesh MeshFor(PropAppearance.Kind appearance)
    {
      if (appearance.HasMesh)
      {
        return ResourceLoader.Load<Godot.Mesh>(appearance.MeshPath);
      }

      var height = HeightOf(appearance);
      var width = appearance.PlaceholderWidth;
      var material = new StandardMaterial3D { AlbedoColor = appearance.PlaceholderColour };
      if (appearance.PlaceholderGlow > 0f)
      {
        material.EmissionEnabled = true;
        material.Emission = appearance.PlaceholderColour;
        material.EmissionEnergyMultiplier = appearance.PlaceholderGlow;
      }

      return appearance.Shape switch
      {
        PropAppearance.PlaceholderShape.Cone => new CylinderMesh
        {
          TopRadius = 0f, BottomRadius = width * 0.5f, Height = height, Material = material
        },
        PropAppearance.PlaceholderShape.Crystal => new CylinderMesh
        {
          TopRadius = width * 0.3f, BottomRadius = width * 0.5f, Height = height, RadialSegments = 6, Material = material
        },
        _ => new BoxMesh { Size = new Vector3(width, height, width), Material = material }
      };
    }

    private static float HeightOf(PropAppearance.Kind appearance)
    {
      if (appearance.StructureHeight > 0f)
      {
        return appearance.StructureHeight;
      }

      return appearance.NaturalHeight > 0f ? appearance.NaturalHeight : 1f;
    }

    /// <summary>
    /// Floor on a click target's width, for the reason <see cref="StaticEntityRenderer"/>'s own floor exists:
    /// a target you have to aim at is worse than one slightly bigger than it looks.
    /// </summary>
    private const float MinPickWidth = 0.6f;

    private const string ConstructionShaderPath =
      "res://Game/Entity/Visual/StructureVisual/construction.gdshader";
  }
}
