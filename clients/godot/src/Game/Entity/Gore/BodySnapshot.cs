using System;
using System.Collections.Generic;
using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>
  /// The meshes of a body in the pose it is drawn in. Taking it needs the main thread, <see cref="ToSkin"/> does not.
  /// </summary>
  public sealed class BodySnapshot
  {
    private static readonly StringName EyeCell = "eye_cell";

    private readonly List<Surface> _surfaces = new();

    private sealed record Surface(Material Material, Godot.Collections.Array Arrays, Transform3D Place);

    /// <summary>By surface of the skin.</summary>
    public IReadOnlyList<Material> Materials => _surfaces.ConvertAll(surface => surface.Material);

    /// <summary>Which face is shown, or nil for a body without a face atlas.</summary>
    public Variant Eyes { get; private set; }

    /// <returns>null for a body that draws no mesh.</returns>
    public static BodySnapshot Of(Node3D body)
    {
      var snapshot = new BodySnapshot();
      var meshes = body.FindChildren("*", nameof(MeshInstance3D), true, false).OfType<MeshInstance3D>();
      foreach (var mesh in meshes.Prepend(body as MeshInstance3D))
      {
        if (mesh?.Mesh != null && mesh.IsVisibleInTree())
        {
          snapshot.Add(mesh);
        }
      }

      return snapshot._surfaces.Count > 0 ? snapshot : null;
    }

    public BodySkin ToSkin() => new(_surfaces.ConvertAll(TrianglesOf));

    private void Add(MeshInstance3D instance)
    {
      var isSkinned = instance.Skin != null && instance.GetNodeOrNull(instance.Skeleton) is Skeleton3D;
      // Nothing is baked without a renderer, as in a headless run.
      var mesh = (isSkinned ? instance.BakeMeshFromCurrentSkeletonPose() : null) ?? instance.Mesh;
      for (var surface = 0; surface < mesh.GetSurfaceCount(); surface++)
      {
        // Asked of the instance: a baked mesh has no materials.
        _surfaces.Add(new Surface(
          instance.GetActiveMaterial(surface), mesh.SurfaceGetArrays(surface), instance.GlobalTransform));
      }

      var eyes = instance.GetInstanceShaderParameter(EyeCell);
      if (eyes.VariantType != Variant.Type.Nil)
      {
        Eyes = eyes;
      }
    }

    private static List<BodyVertex> TrianglesOf(Surface surface)
    {
      var arrays = surface.Arrays;
      var place = surface.Place;
      var turn = place.Basis.Inverse().Transposed();

      var positions = arrays[(int)Mesh.ArrayType.Vertex].AsVector3Array();
      var normals = ArrayOf(arrays, Mesh.ArrayType.Normal, value => value.AsVector3Array());
      var tangents = ArrayOf(arrays, Mesh.ArrayType.Tangent, value => value.AsFloat32Array());
      var colours = ArrayOf(arrays, Mesh.ArrayType.Color, value => value.AsColorArray());
      var uvs = ArrayOf(arrays, Mesh.ArrayType.TexUV, value => value.AsVector2Array());
      var uvs2 = ArrayOf(arrays, Mesh.ArrayType.TexUV2, value => value.AsVector2Array());
      var indices = ArrayOf(arrays, Mesh.ArrayType.Index, value => value.AsInt32Array()) ??
                    Enumerable.Range(0, positions.Length).ToArray();

      var skin = new List<BodyVertex>(indices.Length);
      foreach (var i in indices)
      {
        var tangent = tangents == null
          ? Vector3.Right
          : new Vector3(tangents[i * 4], tangents[i * 4 + 1], tangents[i * 4 + 2]);
        tangent = (place.Basis * tangent).Normalized();

        skin.Add(new BodyVertex(
          place * positions[i],
          normals == null ? Vector3.Up : (turn * normals[i]).Normalized(),
          new Vector4(tangent.X, tangent.Y, tangent.Z, tangents?[i * 4 + 3] ?? 1.0f),
          colours?[i] ?? Colors.White,
          uvs?[i] ?? Vector2.Zero,
          uvs2?[i] ?? Vector2.Zero));
      }

      return skin;
    }

    /// <summary>One of a surface's arrays, or null when the mesh has none.</summary>
    private static T[] ArrayOf<T>(Godot.Collections.Array arrays, Mesh.ArrayType type, Func<Variant, T[]> read)
    {
      var value = arrays[(int)type];
      var array = value.VariantType == Variant.Type.Nil ? null : read(value);

      return array is { Length: > 0 } ? array : null;
    }
  }
}
