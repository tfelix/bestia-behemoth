using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>
  /// The mesher's output, byte for byte, against digests taken from a plain cell-by-cell version of the same algorithm.
  /// </summary>
  /// <remarks>
  /// The mesher takes shortcuts - whole vectors of cells, integers for fractions, passes left out - which must not show.
  /// A change that is meant to draw something else takes the new digests from the failure messages.
  /// </remarks>
  public class MesherReferenceTest
  {
    private static readonly BlockAppearance Appearance = TerrainFixtures.Appearance();

    /// <summary>The scenes by name, each with the digest of all its chunks.</summary>
    private static readonly Dictionary<string, (string Digest, Func<FakeChunkSource> Build)> Scenes = new()
    {
      ["dry hills"] = ("51B57FFBA1B6601D", () => Around((x, y) => TerrainFixtures.Rolling(x, y, waterLevel: 0))),
      ["hills in water"] = ("5F4EE21FAF45AD99", () => Around((x, y) => TerrainFixtures.Rolling(x, y))),
      ["hills with chunks missing"] = ("C32FCAFBE6202901", () => Around(
        (x, y) => (x, y) is (1, 0) or (-1, -1) ? null : TerrainFixtures.Rolling(x, y))),
      ["a sheet on a chunk floor"] = ("62F01AB7D481D568", () => Stacked(
        TerrainFixtures.Uniform(0, 0, -1, TerrainFixtures.Water, 255), TerrainFixtures.Uniform(0, 0, 0, 0, 0))),
      ["a sheet with nothing known below"] = ("A47413A5B5D35050", () => Stacked(TerrainFixtures.Flat(0, 0, 0, 0.4))),
      ["ground at a chunk ceiling"] = ("F51A5F3E0A672999", () => Stacked(
        TerrainFixtures.Flat(0, 0, 0, 255.6), TerrainFixtures.Uniform(0, 0, 1, 0, 0))),
      ["thin water on a bed"] = ("E0BE79BD3D06A37E", () => Around((x, y) => TerrainFixtures.Submerged(x, y, 0, 40, 40.2))),
      ["a pool of lava"] = ("B350A63051319CC2", () => Around((x, y) => TerrainFixtures.WithLavaPool(x, y, 40, 43, 42, 20.0))),
      ["a cave"] = ("B77DF91D79F97818", () => Around((x, y) => TerrainFixtures.WithCave(x, y, 60.3, 20, 27))),
      ["a sphere across a chunk edge"] = ("2507E1B66201F01A", () => Around((x, y) => x == 0 && y == 0
        ? TerrainFixtures.SolidWithSphere(x, y, 0, 30.5, 16.5, 100.5, 5.0)
        : TerrainFixtures.Uniform(x, y, 0, TerrainFixtures.Granite, 255))),
      ["a river running downhill"] = ("4CC8F6F8E430B310", () => Around((x, y) => TerrainFixtures.Shore(
        x, y, (_, atY) => 40 + Math.Abs(atY - 16.3) * 0.45 - 3.0, (atX, _) => 40.6 - atX * 0.03))),
      ["noise"] = ("68B0BAEF6A54B023", Noise)
    };

    public static IEnumerable<object[]> Names => Scenes.Keys.Select(name => new object[] { name });

    [Theory]
    [MemberData(nameof(Names))]
    public void The_mesh_is_the_reference_mesh(string scene)
    {
      Assert.Equal(Scenes[scene].Digest, DigestOf(scene, SurfaceNets.Build));
    }

    /// <summary>One digest over every chunk of a scene.</summary>
    internal static string DigestOf(
      string scene, Func<IChunkSource, ChunkKey, BlockAppearance, float, ChunkWrap, ChunkMesh> build)
    {
      var source = Scenes[scene].Build();
      var keys = new List<ChunkKey>();
      for (var z = -1; z <= 1; z++)
      for (var y = -1; y <= 1; y++)
      for (var x = -1; x <= 1; x++)
      {
        keys.Add(new ChunkKey(x, y, z));
      }

      return MeshDigest.Of(keys
        .Where(key => source.Get(key) != null)
        .Select(key => build(source, key, Appearance, 1.0f, ChunkWrap.None))
        .ToArray());
    }

    private static FakeChunkSource Around(Func<int, int, VoxelChunk> build)
    {
      var source = new FakeChunkSource();
      for (var y = -1; y <= 1; y++)
      {
        for (var x = -1; x <= 1; x++)
        {
          var chunk = build(x, y);
          if (chunk != null)
          {
            source.Put(chunk);
          }
        }
      }

      return source;
    }

    private static FakeChunkSource Stacked(params VoxelChunk[] chunks)
    {
      var source = new FakeChunkSource();
      foreach (var chunk in chunks)
      {
        source.Put(chunk);
      }

      return source;
    }

    /// <summary>Short runs of every material, some the palette does not know, meeting in every way there is.</summary>
    private static FakeChunkSource Noise()
    {
      var ids = new byte[]
      {
        TerrainFixtures.Air, TerrainFixtures.Water, TerrainFixtures.Lava, TerrainFixtures.Granite,
        TerrainFixtures.Sand, TerrainFixtures.Grass, TerrainFixtures.GoldOre, 200
      };

      var source = new FakeChunkSource();
      var state = 1u;
      int Next(int bound)
      {
        // Written out, because Random does not promise the same numbers in every version of .NET.
        state = state * 1664525 + 1013904223;
        return (int)((state >> 16) % (uint)bound);
      }

      for (var chunkZ = -1; chunkZ <= 0; chunkZ++)
      {
        for (var chunkX = -1; chunkX <= 0; chunkX++)
        {
          var chunk = TerrainFixtures.Uniform(chunkX, 0, chunkZ, 0, 0);
          var at = 0;
          while (at < chunk.Volume)
          {
            var run = Math.Min(1 + Next(24), chunk.Volume - at);
            var id = ids[Next(ids.Length)];
            for (var i = 0; i < run; i++)
            {
              chunk.Blocks[at + i] = id;
              chunk.Occupancy[at + i] = (byte)(id == 0 ? 0 : i == run - 1 ? 1 + Next(255) : 255);
            }

            at += run;
          }

          source.Put(chunk);
        }
      }

      return source;
    }
  }
}
