using System;
using System.Collections.Generic;
using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>The meshes of the lumps, about one metre wide. A few of each, shared by every body.</summary>
  public sealed class LumpMeshes
  {
    private const int RoughShapes = 4;

    private readonly Dictionary<LumpShape, Mesh[]> _meshes = new();

    public Mesh Any(LumpShape shape)
    {
      if (!_meshes.TryGetValue(shape, out var meshes))
      {
        meshes = Build(shape);
        _meshes[shape] = meshes;
      }

      return meshes[GD.RandRange(0, meshes.Length - 1)];
    }

    private static Mesh[] Build(LumpShape shape) => shape switch
    {
      LumpShape.Rough => Enumerable.Range(1, RoughShapes).Select(Crumpled).ToArray<Mesh>(),
      LumpShape.Part => new Mesh[]
      {
        new CylinderMesh { TopRadius = 0.5f, BottomRadius = 0.5f, Height = 0.4f, RadialSegments = 6, Rings = 1 },
        new BoxMesh { Size = new Vector3(1.0f, 0.18f, 0.45f) }
      },
      _ => new Mesh[] { new SphereMesh { Radius = 0.5f, Height = 1.0f, RadialSegments = 14, Rings = 8 } }
    };

    /// <summary>A coarse ball with its corners pushed in and out, and a flat shade on every face.</summary>
    private static ArrayMesh Crumpled(int seed)
    {
      var ball = new SphereMesh { Radius = 0.5f, Height = 1.0f, RadialSegments = 7, Rings = 4 }.GetMeshArrays();
      var corners = ball[(int)Mesh.ArrayType.Vertex].AsVector3Array();
      var indices = ball[(int)Mesh.ArrayType.Index].AsInt32Array();
      var random = new Random(seed);
      var shifts = new Dictionary<Vector3I, float>();

      // Corners that share a place must move together, and a sphere has several at its seam and its poles.
      Vector3 Moved(Vector3 corner)
      {
        var place = (Vector3I)(corner * 1000.0f).Round();
        if (!shifts.TryGetValue(place, out var shift))
        {
          shift = 0.62f + 0.5f * random.NextSingle();
          shifts[place] = shift;
        }

        return corner * shift;
      }

      var skin = new List<BodyVertex>(indices.Length);
      for (var i = 0; i < indices.Length; i += 3)
      {
        var a = Moved(corners[indices[i]]);
        var b = Moved(corners[indices[i + 1]]);
        var c = Moved(corners[indices[i + 2]]);
        var normal = (c - a).Cross(b - a).Normalized();
        if (normal == Vector3.Zero)
        {
          continue;
        }

        foreach (var corner in new[] { a, b, c })
        {
          skin.Add(new BodyVertex(corner, normal, new Vector4(1.0f, 0.0f, 0.0f, 1.0f), Colors.White, Vector2.Zero, Vector2.Zero));
        }
      }

      var mesh = new ArrayMesh();
      mesh.AddSurfaceFromArrays(Mesh.PrimitiveType.Triangles, BodySkin.ToArrays(skin, Vector3.Zero));

      return mesh;
    }
  }
}
