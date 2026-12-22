using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Blood;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>Which deaths blood is drawn for: those seen here, and those read off the server's levels.</summary>
  public class ClientBloodStainsTest
  {
    private const int Size = 32;
    private const long Now = 1_000_000;

    private static readonly ChunkKey Origin = new(0, 0, 0);
    private static readonly ChunkKey West = new(-1, 0, 0);
    private static readonly BloodRules Rules = new(432_000, 16, 220, 2);

    private readonly ClientBloodStains _stains = new();
    private readonly Dictionary<(long X, long Y), int> _levels = new();

    [Fact]
    public void ADeathNobodySawIsReadOffThePeakOfItsPool()
    {
      Pool(10, 12, 220);

      Reconcile(Origin);

      Assert.Equal((10L, 12L), Assert.Single(Tiles()));
      Assert.Equal(0.0, Assert.Single(Ages()), 3);
    }

    [Fact]
    public void AFadedPoolIsAnOlderStain()
    {
      Pool(10, 12, 118);

      Reconcile(Origin);

      // Drawn from 220 down to 16, so 118 is half way.
      Assert.Equal(0.5, Assert.Single(Ages()), 3);
    }

    [Fact]
    public void AStainSeenHereIsNotDoubledByTheServersLevels()
    {
      var seen = new BloodStain(10, 12, 40, Now);
      _stains.Spill(Origin, seen);
      Pool(10, 12, 220);

      Reconcile(Origin);

      Assert.Equal(seen, Assert.Single(Stains()).Stain);
    }

    [Fact]
    public void TwoPoolsApartAreTwoStains()
    {
      Pool(5, 5, 220);
      Pool(12, 5, 200);

      Reconcile(Origin);

      Assert.Equal(new[] { (5L, 5L), (12L, 5L) }, Tiles());
    }

    [Fact]
    public void EqualTilesSideBySideAreOneStain()
    {
      _levels[(8, 8)] = _levels[(9, 8)] = _levels[(8, 9)] = _levels[(9, 9)] = 255;

      Reconcile(Origin);

      Assert.Single(Stains());
    }

    [Fact]
    public void BloodTheServerNoLongerHasIsDropped()
    {
      _stains.Spill(Origin, new BloodStain(10, 12, 40, Now));

      Reconcile(Origin);

      Assert.Empty(Stains());
    }

    [Fact]
    public void BloodTooFaintToDrawIsNoStain()
    {
      _levels[(4, 4)] = 15;

      Reconcile(Origin);

      Assert.Empty(Stains());
    }

    [Fact]
    public void ARimIsNoStainOnceTheColumnWithItsPeakIsKnown()
    {
      // The body fell at (-1, 10), but only the eastern column has arrived.
      Pool(-1, 10, 220);
      var all = new Dictionary<(long X, long Y), int>(_levels);
      _levels.Keys.Where(tile => tile.X < 0).ToList().ForEach(tile => _levels.Remove(tile));
      Reconcile(Origin);
      Assert.Equal((0L, 10L), Assert.Single(Tiles()));

      all.ToList().ForEach(level => _levels[level.Key] = level.Value);
      _stains.ForgetGuessesBeside(West, Origin, Size);
      Reconcile(Origin);
      Reconcile(West);

      Assert.Equal((-1L, 10L), Assert.Single(Tiles()));
    }

    [Fact]
    public void AStainSeenHereIsNoGuess()
    {
      _stains.Spill(Origin, new BloodStain(0, 10, 40, Now));

      _stains.ForgetGuessesBeside(West, Origin, Size);

      Assert.Single(Stains());
    }

    [Fact]
    public void OnACrowdedSpotTheOldestStainGivesWay()
    {
      var spots = new (long X, long Y)[] { (10, 10), (11, 10), (10, 11), (11, 11), (12, 11) };
      foreach (var (x, y) in spots)
      {
        _stains.Spill(Origin, new BloodStain(x, y, 40, Now));
      }

      Assert.Equal(ClientBloodStains.MostInOnePlace, Stains().Count);
      Assert.DoesNotContain((10L, 10L), Tiles());
    }

    [Fact]
    public void FadedBloodIsForgotten()
    {
      _stains.Spill(Origin, new BloodStain(10, 12, 40, Now));

      Assert.False(_stains.Age(Rules, Now + 300_000));
      Assert.True(_stains.Age(Rules, Now + 346_000));
      Assert.Empty(Stains());
    }

    private void Reconcile(ChunkKey column) =>
      _stains.Reconcile(column, Size, Rules, Now, (x, y) => _levels.GetValueOrDefault((x, y)));

    /// <summary>What a death soaks into the ground, by the server's falloff.</summary>
    private void Pool(long centreX, long centreY, int peak)
    {
      for (var dy = -2; dy <= 2; dy++)
      {
        for (var dx = -2; dx <= 2; dx++)
        {
          var share = 1.0 - Math.Sqrt(dx * dx + dy * dy) / 3.0;
          if (share > 0.0 && dx * dx + dy * dy <= 4)
          {
            _levels[(centreX + dx, centreY + dy)] = (int)(peak * share);
          }
        }
      }
    }

    private List<(BloodStain Stain, double Age)> Stains()
    {
      var found = new List<(BloodStain, double)>();
      _stains.ForEach(Rules, Now, (stain, age) => found.Add((stain, age)));

      return found;
    }

    private IEnumerable<(long, long)> Tiles() => Stains().Select(found => (found.Stain.VoxelX, found.Stain.VoxelY));

    private IEnumerable<double> Ages() => Stains().Select(found => found.Age);
  }
}
