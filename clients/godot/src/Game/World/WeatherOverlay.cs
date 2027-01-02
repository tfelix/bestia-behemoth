using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Puts the weather onto what does not draw it itself, by laying <c>weather_overlay.gdshader</c> over it.
  /// </summary>
  /// <remarks>
  /// An overlay is a second draw per object, so it is attached only while the ground is wet or snow is
  /// falling or lying somewhere, and taken off again in dry weather. Objects register once when they are built;
  /// <see cref="WeatherState"/> switches the whole group.
  /// </remarks>
  public static class WeatherOverlay
  {
    private const string ShaderPath = "res://Game/World/Shader/weather_overlay.gdshader";
    private const string EntityUberShaderPath = "res://Game/Entity/Fx/Shader/entity_uber.gdshader";
    private const string PropShaderPath = "res://Game/World/Shader/prop.gdshader";
    private const string TreeShaderPath = "res://Game/Terrain/Trees/tree.gdshader";

    private static readonly StringName Group = "weather_overlay";
    private static readonly StringName MovingMeta = "weather_overlay_moving";
    private static readonly StringName SnowShare = "snow_share";
    private static readonly StringName CapMetres = "cap_metres";

    private static ShaderMaterial _still;
    private static ShaderMaterial _moving;

    private static readonly StringName DryGroup = "stays_dry";

    /// <summary>Whether the overlay is on, which every newly registered object follows too.</summary>
    public static bool Active { get; private set; }

    /// <summary>
    /// Lets every mesh under <paramref name="root"/> get wet and snowy.
    /// </summary>
    /// <remarks>
    /// A character drawn with the entity uber material or a prop drawn with the prop shader is skipped: they draw
    /// their own weather in the same pass, so an overlay would only cost a second draw.
    ///
    /// <para>
    /// So is a mesh with an alpha-scissored surface, such as a tree's leaf cards. The overlay is a second pass
    /// that cannot see the first one's cutout, so it would paint every leaf card as a whole rectangle. The
    /// tree shader cuts out in a shader of its own, which no material flag shows, so it is named; it draws
    /// its own weather instead.
    /// </para>
    ///
    /// <para>
    /// Particles are skipped too: on wet ground each one would show the film as a dark rectangle. A scene of flat
    /// quads that glow has the same trouble and stays dry by the node group <see cref="DryGroup"/>, which covers
    /// everything below the node.
    /// </para>
    /// </remarks>
    /// <param name="moving">For what walks through the snow: it gets a frost rather than a cap.</param>
    public static void Register(Node root, bool moving)
    {
      if (root.IsInGroup(DryGroup))
      {
        return;
      }

      if (root is GeometryInstance3D geometry and not (GpuParticles3D or CpuParticles3D) &&
          !DrawsOwnWeather(geometry) &&
          !HasCutout(geometry))
      {
        geometry.AddToGroup(Group);
        geometry.SetMeta(MovingMeta, moving);
        geometry.MaterialOverlay = Active ? MaterialFor(moving) : null;
      }

      foreach (var child in root.GetChildren())
      {
        Register(child, moving);
      }
    }

    /// <summary>Keeps every prop under <paramref name="root"/> dry, for what stands under a roof.</summary>
    public static void KeepDry(Node root)
    {
      if (root is GeometryInstance3D geometry && ShaderOf(geometry) == PropShaderPath)
      {
        PropMaterial.KeepDry(geometry);
      }

      foreach (var child in root.GetChildren())
      {
        KeepDry(child);
      }
    }

    public static void SetActive(SceneTree tree, bool active)
    {
      if (active == Active)
      {
        return;
      }

      Active = active;

      foreach (var node in tree.GetNodesInGroup(Group))
      {
        if (node is GeometryInstance3D geometry)
        {
          geometry.MaterialOverlay = active ? MaterialFor(geometry.GetMeta(MovingMeta).AsBool()) : null;
        }
      }
    }

    private static bool DrawsOwnWeather(GeometryInstance3D geometry) =>
      ShaderOf(geometry) is EntityUberShaderPath or PropShaderPath;

    /// <summary>The path of the shader the node's first surface is drawn with, or null if that is no shader of ours.</summary>
    private static string ShaderOf(GeometryInstance3D geometry)
    {
      var material = geometry.MaterialOverride;
      if (material == null && geometry is MeshInstance3D { Mesh: { } mesh } instance && mesh.GetSurfaceCount() > 0)
      {
        material = instance.GetActiveMaterial(0);
      }
      else if (material == null && geometry is MultiMeshInstance3D { Multimesh.Mesh: { } shared } && shared.GetSurfaceCount() > 0)
      {
        material = shared.SurfaceGetMaterial(0);
      }

      return (material as ShaderMaterial)?.Shader?.ResourcePath;
    }

    private static bool HasCutout(GeometryInstance3D geometry)
    {
      if (geometry is not MeshInstance3D { Mesh: { } mesh } instance)
      {
        return false;
      }

      for (var surface = 0; surface < mesh.GetSurfaceCount(); surface++)
      {
        var material = instance.GetSurfaceOverrideMaterial(surface) ?? mesh.SurfaceGetMaterial(surface);
        if (material is BaseMaterial3D { Transparency: BaseMaterial3D.TransparencyEnum.AlphaScissor }
            or ShaderMaterial { Shader.ResourcePath: TreeShaderPath })
        {
          return true;
        }
      }

      return false;
    }

    private static ShaderMaterial MaterialFor(bool moving)
    {
      if (_still == null)
      {
        var shader = GD.Load<Shader>(ShaderPath);

        _still = new ShaderMaterial { Shader = shader };

        _moving = new ShaderMaterial { Shader = shader };
        _moving.SetShaderParameter(SnowShare, 0.3f);
        _moving.SetShaderParameter(CapMetres, 0.0f);
      }

      return moving ? _moving : _still;
    }
  }
}
