using System;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using BestiaBehemothClient.Game.World.Mesh;

namespace BestiaBehemothClient.Tests
{
  /// <summary>A chunk's mesh boiled down to a hash of every byte the renderer uploads.</summary>
  internal static class MeshDigest
  {
    internal static string Of(params ChunkMesh[] meshes)
    {
      using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);

      foreach (var mesh in meshes)
      {
        foreach (var surface in mesh.Surfaces)
        {
          hash.AppendData(BitConverter.GetBytes(surface?.Vertices.Length ?? -1));
          if (surface == null)
          {
            continue;
          }

          Append(hash, surface.Vertices);
          Append(hash, surface.Normals);
          Append(hash, surface.Colours);
          Append(hash, surface.SlotWeights0);
          Append(hash, surface.SlotWeights1);
          Append(hash, surface.SlotWeights2);
          Append(hash, surface.SlotWeights3);
          Append(hash, surface.Indices);
        }

        // Sorted, because they are a set.
        var missing = mesh.MissingNeighbours.OrderBy(key => (key.X, key.Y, key.Z));
        Append(hash, missing.SelectMany(key => new[] { key.X, key.Y, key.Z }).ToArray());
      }

      return Convert.ToHexString(hash.GetHashAndReset())[..16];
    }

    private static void Append<T>(IncrementalHash hash, T[] values) where T : struct =>
      hash.AppendData(MemoryMarshal.AsBytes(values.AsSpan()));
  }
}
