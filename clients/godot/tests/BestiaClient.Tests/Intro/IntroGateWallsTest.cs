using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;
using Entry = BestiaBehemothClient.Bnet.Message.Map.ChunkStaticEntitiesSMSG.Entry;
using MapStructures = BestiaBehemothClient.Bnet.Message.Map.ChunkStructuresSMSG;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>
  /// The walls across the closed gates, as the client's walk prediction sees them: it stops where the zone stops the
  /// master, so a click past a gate never walks steps the zone then takes back.
  /// </summary>
  public class IntroGateWallsTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();

    [Fact]
    public void A_wall_stands_across_the_way_out_of_the_home_until_she_asks_for_wood()
    {
      var steps = StepsOntoTheGate(IntroStory.HomeExit, fromX: 1, fromY: 0);

      AssertWalledUntilOpened(steps, () => _driver.AgreeToFetchWoodForDoerthe());
    }

    [Fact]
    public void A_wall_stands_across_the_way_north_until_her_note_is_read()
    {
      var steps = StepsOntoTheGate(IntroStory.ArenaPath, fromX: 0, fromY: 1);

      AssertWalledUntilOpened(steps, () =>
      {
        _driver.AgreeToFetchWoodForDoerthe().GatherTheFirewood();
        _driver.Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroDoerthe.NoteEntityId } });
      });
    }

    /// <summary>The steps from the home's side onto each gate tile, and the step one tile further back.</summary>
    private static List<(Step OntoGate, Step BeforeIt)> StepsOntoTheGate(IntroGate gate, int fromX, int fromY)
    {
      var steps = new List<(Step, Step)>();
      for (var y = gate.Tiles.Top; y <= gate.Tiles.Bottom; y++)
      for (var x = gate.Tiles.Left; x <= gate.Tiles.Right; x++)
      {
        var (nearX, nearY) = (x + fromX, y + fromY);
        steps.Add((new Step(nearX, nearY, x, y), new Step(nearX + fromX, nearY + fromY, nearX, nearY)));
      }

      return steps;
    }

    private void AssertWalledUntilOpened(List<(Step OntoGate, Step BeforeIt)> steps, System.Action open)
    {
      var closed = ClientStructures();
      open();
      var opened = ClientStructures();

      // Only steps along the path: most of a gate's tiles are cliff, and the scree at its foot.
      var onOpenGround = steps.Where(step => IsOpen(step.OntoGate) && IsOpen(step.BeforeIt)).ToList();
      Assert.NotEmpty(onOpenGround);
      Assert.All(onOpenGround, step => Assert.True(IsAllowed(step.OntoGate, opened)));

      Assert.All(onOpenGround, step =>
      {
        Assert.False(IsAllowed(step.OntoGate, closed));
        Assert.True(IsAllowed(step.BeforeIt, closed));
      });
    }

    private static bool IsOpen(Step step) =>
      !IntroMapTest.IsRaised(step.FromX, step.FromY) && !IntroMapTest.IsRaised(step.ToX, step.ToY);

    private readonly record struct Step(long FromX, long FromY, long ToX, long ToY);

    /// <summary>By the rule <c>ChunkStreamManager.StepLanding</c> predicts a step with.</summary>
    private static bool IsAllowed(Step step, StructureCells structures) =>
      WalkRules.Check(LocalZoneDriver.Map.Terrain, IntroMap.Wrap, WorldLayout.ChunkSize, WorldLayout.ChunkHeight,
        step.FromX, step.FromY, IntroMap.GroundZ, step.ToX, step.ToY, out _, structures) == WalkRules.Step.Allowed;

    /// <summary>The built pieces as the client holds them after the replies so far: each column's batch, then its changes.</summary>
    private StructureCells ClientStructures()
    {
      var held = new Dictionary<ChunkKey, Dictionary<long, Entry>>();
      foreach (var reply in _driver.Replies)
      {
        if (reply.ChunkStructures is { } batch)
        {
          held[KeyOf(batch.Pos)] = batch.Pieces.Select(piece => MapStructures.EntryOf(batch.Pos, piece))
            .ToDictionary(entry => entry.EntityId);
        }
        else if (reply.StructureDelta is { } delta && held.TryGetValue(KeyOf(delta.Pos), out var pieces))
        {
          foreach (var id in delta.Removed)
          {
            pieces.Remove((long)id);
          }

          foreach (var piece in delta.Added)
          {
            pieces[(long)piece.PieceId] = MapStructures.EntryOf(delta.Pos, piece);
          }
        }
      }

      var structures = new StructureCells();
      foreach (var (column, pieces) in held)
      {
        structures.ReplaceColumn(column, pieces.Values);
      }

      return structures;
    }

    private static ChunkKey KeyOf(ChunkPos pos) => new(pos.X, pos.Y, pos.Z);
  }
}
