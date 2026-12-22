using System.Collections.Generic;
using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>A body's skin as triangles around <see cref="Centre"/>, in world metres.</summary>
  public sealed class BodySkin
  {
    /// <param name="surfaces">Triangles in world coordinates, three vertices each, for each of the body's materials.</param>
    public BodySkin(IReadOnlyList<List<BodyVertex>> surfaces)
    {
      var bounds = BoundsOf(surfaces);
      Centre = bounds.GetCenter();
      Size = bounds.Size;
      Surfaces = surfaces;

      foreach (var skin in surfaces)
      {
        for (var i = 0; i < skin.Count; i++)
        {
          skin[i] = skin[i] with { Position = skin[i].Position - Centre };
        }
      }
    }

    public IReadOnlyList<List<BodyVertex>> Surfaces { get; }

    public Vector3 Centre { get; }

    public Vector3 Size { get; }

    public static Aabb BoundsOf(IEnumerable<List<BodyVertex>> surfaces)
    {
      var least = Vector3.Inf;
      var most = -Vector3.Inf;
      foreach (var vertex in surfaces.SelectMany(skin => skin))
      {
        least = least.Min(vertex.Position);
        most = most.Max(vertex.Position);
      }

      return new Aabb(least, most - least);
    }

    /// <summary>Triangles as a mesh takes them, moved so that <paramref name="origin"/> is its middle.</summary>
    public static Godot.Collections.Array ToArrays(List<BodyVertex> skin, Vector3 origin)
    {
      var positions = new Vector3[skin.Count];
      var normals = new Vector3[skin.Count];
      var tangents = new float[skin.Count * 4];
      var colours = new Color[skin.Count];
      var uvs = new Vector2[skin.Count];
      var uvs2 = new Vector2[skin.Count];
      for (var i = 0; i < skin.Count; i++)
      {
        var vertex = skin[i];
        positions[i] = vertex.Position - origin;
        normals[i] = vertex.Normal;
        tangents[i * 4] = vertex.Tangent.X;
        tangents[i * 4 + 1] = vertex.Tangent.Y;
        tangents[i * 4 + 2] = vertex.Tangent.Z;
        tangents[i * 4 + 3] = vertex.Tangent.W;
        colours[i] = vertex.Colour;
        uvs[i] = vertex.Uv;
        uvs2[i] = vertex.Uv2;
      }

      var arrays = new Godot.Collections.Array();
      arrays.Resize((int)Mesh.ArrayType.Max);
      arrays[(int)Mesh.ArrayType.Vertex] = positions;
      arrays[(int)Mesh.ArrayType.Normal] = normals;
      arrays[(int)Mesh.ArrayType.Tangent] = tangents;
      arrays[(int)Mesh.ArrayType.Color] = colours;
      arrays[(int)Mesh.ArrayType.TexUV] = uvs;
      arrays[(int)Mesh.ArrayType.TexUV2] = uvs2;

      return arrays;
    }
  }
}
