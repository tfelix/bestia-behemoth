using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;
using L = BestiaBehemothClient.Intro.IntroLayout;

namespace BestiaBehemothClient.Tests.Intro
{
  public class IntroStoryTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();
    private Vec3 _at = IntroMaster.SpawnTile();

    [Fact]
    public void The_master_wakes_up_and_thinks_of_their_girlfriend()
    {
      Assert.Equal(new[] { IntroStory.Cues.Opening, IntroStory.Cues.WakeUp }, _driver.Cues);
      Assert.Empty(_driver.SpokenKeys);

      _driver.Run(IntroStory.WakeUpThoughtDelaySeconds + 0.1);

      Assert.Equal(new[] { "INTRO_THOUGHT_WAKE", "INTRO_THOUGHT_GET_DRESSED" }, _driver.SpokenKeys);
      var thought = _driver.Conversations.First();
      Assert.Equal(IntroMaster.EntityId, thought.SpeakerEntityId);
      Assert.Equal(IntroMaster.Name, thought.SpeakerName);
      Assert.Empty(thought.Options);
    }

    [Fact]
    public void Until_the_opening_has_played_the_master_neither_walks_nor_thinks()
    {
      var driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks();
      driver.Run(60.0);
      driver.WalkTo(_at.X - 2, _at.Y, seconds: 2);

      Assert.Equal(new[] { IntroStory.Cues.Opening }, driver.Cues);
      Assert.Empty(driver.SpokenKeys);
      Assert.DoesNotContain(driver.ComponentsOf(IntroMaster.EntityId), c => c.Path?.Path != null);

      driver.WakeUp();
      driver.WalkTo(_at.X - 2, _at.Y, seconds: 2);

      Assert.Contains(driver.ComponentsOf(IntroMaster.EntityId), c => c.Path?.Path != null);
    }

    [Fact]
    public void The_master_wakes_up_only_once()
    {
      _driver.WakeUp();
      _driver.Run(IntroStory.WakeUpThoughtDelaySeconds + 0.1);

      Assert.Single(_driver.Cues, c => c == IntroStory.Cues.WakeUp);
      Assert.Single(_driver.SpokenKeys, key => key == "INTRO_THOUGHT_WAKE");
    }

    [Fact]
    public void The_way_out_of_the_home_stays_closed_until_Doerthe_asks_for_wood()
    {
      _driver.Run(IntroStory.WakeUpThoughtDelaySeconds + 0.1);
      LeaveTheHouse();

      var walk = WalkWestAlongThePath(L.NorthPath.CentreX);
      Assert.Equal(IntroStory.HomeExit.Tiles.Left + 1, walk[^1].X);
      Assert.Equal("INTRO_THOUGHT_DOERTHE_FIRST", _driver.SpokenKeys.Last());

      _driver.Run(walk.Count / IntroMaster.Speed + 1.0);
      _at = walk[^1];
      _driver.AgreeToFetchWoodForDoerthe();

      Assert.Equal(L.NorthPath.CentreX, WalkWestAlongThePath(L.NorthPath.CentreX)[^1].X);
    }

    [Fact]
    public void A_gate_thinks_its_line_once_however_often_it_is_clicked()
    {
      LeaveTheHouse();
      WalkWestAlongThePath(L.NorthPath.CentreX);
      Move(Line(_at, -1, 0, 10));
      Move(Line(_at, -1, 0, 10));

      Assert.Single(_driver.SpokenKeys, key => key == "INTRO_THOUGHT_DOERTHE_FIRST");
    }

    [Fact]
    public void Pushing_against_a_closed_gate_says_why_it_is_closed_without_walking()
    {
      LeaveTheHouse();
      var gate = IntroStory.HomeExit.Tiles;
      _driver.Replies.Clear();

      _driver.Zone.WalkInto(gate.Left, gate.Top);
      Assert.Equal(new[] { "INTRO_THOUGHT_DOERTHE_FIRST" }, _driver.SpokenKeys);

      _driver.Zone.WalkInto(gate.Left, gate.Top);
      _driver.Zone.WalkInto(_at.X, _at.Y);
      Assert.Single(_driver.SpokenKeys);
    }

    [Fact]
    public void The_way_west_begins_once_the_master_has_left_the_home()
    {
      LeaveTheHouse();
      _driver.AgreeToFetchWoodForDoerthe();
      Assert.DoesNotContain(IntroStory.Cues.WayWest, _driver.Cues);

      var west = WalkWestAlongThePath(L.NorthPath.CentreX);
      _driver.Run(west.Count / IntroMaster.Speed + 1.0);

      Assert.Single(_driver.Cues, c => c == IntroStory.Cues.WayWest);
    }

    [Fact]
    public void Firewood_comes_before_the_way_north()
    {
      LeaveTheHouse();
      _driver.AgreeToFetchWoodForDoerthe();
      var west = WalkWestAlongThePath(L.NorthPath.CentreX);
      Assert.Equal(L.NorthPath.CentreX, west[^1].X);
      _driver.Run(west.Count / IntroMaster.Speed + 1.0);
      _at = west[^1];

      var north = DecodedPath(Move(Line(_at, 0, -1, 30)));

      Assert.Equal(IntroStory.ArenaPath.Tiles.Top + 1, north[^1].Y);
      Assert.Equal("INTRO_THOUGHT_FIREWOOD_FIRST", _driver.SpokenKeys.Last());
    }

    /// <summary>Opens the door the story's way, then walks from the bed out through it, onto the path's row.</summary>
    private void LeaveTheHouse()
    {
      _driver.EmptyTheChestAndEatTheApple();
      _driver.Run(1.0);

      var east = IntroHouse.DoorX - _at.X;
      var toDoor = Line(_at, System.Math.Sign(east), 0, (int)System.Math.Abs(east));
      var outside = Line(toDoor[^1], 0, 1, (int)(IntroHouse.Room.Bottom + 2 - _at.Y));
      var walk = DecodedPath(Move(toDoor.Concat(outside).ToList()));
      Assert.Equal(outside[^1], walk[^1]);

      _driver.Run(walk.Count / IntroMaster.Speed + 1.0);
      _at = walk[^1];
    }

    /// <summary>West along the row the master stands on, which runs along the path, to <paramref name="toX"/>.</summary>
    private List<Vec3> WalkWestAlongThePath(int toX) => DecodedPath(Move(Line(_at, -1, 0, (int)(_at.X - toX))));

    private PathComponentSMSG Move(List<Vec3> leg)
    {
      var move = new MoveEntity { EntityId = IntroMaster.EntityId, FirstLeg = DeltaPathConvert.Encode(leg) };
      move.Waypoints.Add(leg[^1]);
      var before = _driver.Replies.Count;
      _driver.Send(new Envelope { MoveEntity = move });
      _driver.Zone.Tick(0.05);

      return _driver.Replies.Skip(before).Where(r => r.StateBatch != null)
        .SelectMany(r => r.StateBatch.Updates.SelectMany(u => u.Components))
        .Select(c => c.Path).LastOrDefault(p => p != null);
    }

    private static List<Vec3> DecodedPath(PathComponentSMSG path) => DeltaPathConvert.Decode(path.Path);

    private static List<Vec3> Line(Vec3 from, int dx, int dy, int steps) => Enumerable.Range(1, steps)
      .Select(i => new Vec3 { X = from.X + dx * i, Y = from.Y + dy * i, Z = from.Z })
      .ToList();
  }
}
