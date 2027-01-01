using System.Linq;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>How a building opens over the player, and closes behind them.</summary>
  public class BuildingCutawayTest
  {
    private const int House = 2;
    private const float Frame = 1f / 60f;
    private const float Upstairs = 3.5f;

    private readonly BuildingFootprint _home = HouseAt(0);
    private readonly BuildingFootprint _next = HouseAt(8);
    private readonly BuildingFootprint _third = HouseAt(40);
    private readonly BuildingCutaway _cutaway = new();

    [Fact]
    public void OnlyTheEnteredBuildingIsCut()
    {
      Run(_home, 0f, 2f);

      Assert.True(_cutaway.IsCut(new Vector3(2.5f, Upstairs, 2.5f)));
      Assert.False(_cutaway.IsCut(new Vector3(2.5f, 0f, 2.5f)));
      // Wall to wall with it.
      Assert.False(_cutaway.IsCut(new Vector3(8.5f, Upstairs, 2.5f)));
    }

    [Fact]
    public void ItOpensFromTheRidgeDownAndClosesFromTheWallsUp()
    {
      _cutaway.Follow(_home, 0f, Frame);
      var opening = _cutaway.Openings.Single(o => o.Building != null);
      Assert.InRange(opening.Height, _home.Ridge - 0.5f, _home.Ridge);

      Run(_home, 0f, 2f);
      Assert.Equal(1.5f, opening.Height, 0.001f);
      Assert.Equal(0f, opening.Fade, 0.001f);
      Assert.Equal(1f, opening.Openness);

      _cutaway.Follow(null, 0f, Frame);
      Assert.InRange(opening.Height, 1.5f, 2f);
      Assert.True(_cutaway.IsActive);

      Run(null, 0f, 2f);
      Assert.False(_cutaway.IsActive);
    }

    [Fact]
    public void GoingBackInTurnsTheRoofAround()
    {
      Run(_home, 0f, 2f);
      Run(null, 0f, 0.4f);
      var opening = _cutaway.Openings.Single(o => o.Building != null);
      var height = opening.Height;

      _cutaway.Follow(_home, 0f, Frame);

      Assert.Equal(height, opening.Height, 0.1f);
      Assert.Single(_cutaway.Openings, o => o.Building != null);
    }

    [Fact]
    public void UpstairsTheStoreyComesBackAndTheRoofStaysAway()
    {
      Run(_home, 0f, 2f);

      for (var seconds = 0f; seconds < 1f; seconds += Frame)
      {
        _cutaway.Follow(_home, Upstairs, Frame);
        Assert.True(_cutaway.IsCut(new Vector3(2.5f, 6f, 2.5f)));
      }

      Assert.False(_cutaway.IsCut(new Vector3(2.5f, Upstairs, 2.5f)));
    }

    [Fact]
    public void OneHouseClosesWhileTheNextOneOpens()
    {
      Run(_home, 0f, 2f);
      Run(_next, 0f, 0.3f);

      Assert.Equal(_next, _cutaway.Entered);
      Assert.Equal(2, _cutaway.Openings.Count(o => o.Building != null));

      Run(_third, 0f, 0.1f);
      Assert.Equal(_third, _cutaway.Entered);
      Assert.Contains(_cutaway.Openings, o => o.Building == _home || o.Building == _next);
    }

    private void Run(BuildingFootprint building, float feet, float seconds)
    {
      for (var passed = 0f; passed < seconds; passed += Frame)
      {
        _cutaway.Follow(building, feet, Frame);
      }
    }

    private static BuildingFootprint HouseAt(long x)
    {
      Assert.True(ShippedPrefabs.Catalogue.TryGet(House, out var prefab));

      return BuildingFootprint.Of(prefab, new ChunkStructuresSMSG.PrefabPlacement(House, 0, x, 0, 0));
    }
  }
}
