using System;
using System.IO;
using BestiaBehemothClient.Game.World.Prefabs;

namespace BestiaBehemothClient.Tests
{
  /// <summary>The prefabs the client ships, read without Godot.</summary>
  internal static class ShippedPrefabs
  {
    internal static readonly PrefabCatalogue Catalogue =
      PrefabCatalogue.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "prefabs.json")));
  }
}
