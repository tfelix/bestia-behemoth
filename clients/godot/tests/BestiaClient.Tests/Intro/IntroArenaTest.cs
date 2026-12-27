using System.Linq;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;
using L = BestiaBehemothClient.Intro.IntroLayout;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>The way to the stone circle: the storm in the arena, the stop at the ring, the rifts and the Herald.</summary>
  public class IntroArenaTest
  {
    private static readonly Vec3 InTheArena = new() { X = L.NorthPath.CentreX, Y = L.Arena.Bottom - 10, Z = IntroMap.GroundZ };
    private static readonly Vec3 PastTheRing = new() { X = L.CircleCentreX, Y = L.CircleCentreY, Z = IntroMap.GroundZ };

    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();

    public IntroArenaTest()
    {
      _driver.AgreeToFetchWoodForDoerthe();
      _driver.GatherTheFirewood();
      _driver.Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroDoerthe.NoteEntityId } });
      WalkTo(InTheArena, seconds: 40);
    }

    [Fact]
    public void The_storm_strikes_around_the_master_on_the_way_north_and_the_grass_burns()
    {
      Assert.Equal(4, _driver.Replies.Last(r => r.Weather != null).Weather.DoomLevel);

      _driver.Run(6.0);

      var lightning = _driver.CuesOnTiles.Where(c => c.Name == IntroStory.Cues.Lightning)
        .Select(c => (X: (long)c.Tile!.Value.X, Y: (long)c.Tile.Value.Y)).ToList();
      var fireballs = _driver.Replies.Where(r => r.SkillFx != null).Select(r => r.SkillFx).ToList();
      Assert.NotEmpty(lightning);
      Assert.NotEmpty(fireballs);
      Assert.All(fireballs, f => Assert.Equal(LocalZone.FireBallSkillId, f.SkillId));
      Assert.All(lightning.Concat(fireballs.Select(f => (f.At.X, f.At.Y))), tile => Assert.True(
        L.Arena.Contains(tile.X, tile.Y) || L.NorthPath.Contains(tile.X, tile.Y)));
      Assert.Contains(_driver.Replies, r => r.ChunkGroundOverlay?.Burning.Any(b => b != 0) == true);
    }

    [Fact]
    public void The_first_fireball_falls_on_the_path_north_and_reminds_the_master_of_the_dream()
    {
      var fire = _driver.IndexOf(r => r.SkillFx != null);
      var arena = _driver.IndexOf(r => r.Weather?.DoomLevel == 4);
      var thought = _driver.IndexOf(r => r.Conversation?.Speech.Key == "INTRO_THOUGHT_RAINING_FIRE");

      Assert.InRange(fire, 0, arena);
      Assert.True(thought > fire);
      Assert.Single(_driver.SpokenKeys, key => key == "INTRO_THOUGHT_RAINING_FIRE");
    }

    [Fact]
    public void At_the_ring_the_master_stops_and_the_rifts_tear_open()
    {
      WalkTo(PastTheRing, seconds: 12);

      var at = _driver.ComponentsOf(IntroMaster.EntityId).Last(c => c.Path?.StopPosition != null).Path.StopPosition;
      Assert.InRange(L.DistanceToCircleCentre(at.X, at.Y), L.SummoningRingRadius - 1, IntroStory.CircleStopRadius);
      Assert.Contains(IntroStory.Cues.RiftOpens, _driver.Cues);

      var rifts = Enumerable.Range(0, 5).Select(i => IntroHerald.FirstRiftEntityId + (ulong)i)
        .Select(id => _driver.ComponentsOf(id).Single(c => c.Visual != null).Visual).ToList();
      Assert.All(rifts, v => Assert.Equal((VisualKind.Structure, IntroHerald.RiftGateKind), (v.Kind, v.Id)));
    }

    [Fact]
    public void Once_held_at_the_ring_the_master_takes_no_order_to_walk()
    {
      WalkTo(PastTheRing, seconds: 12);
      var before = _driver.Replies.Count;

      WalkTo(InTheArena, seconds: 3);

      Assert.DoesNotContain(_driver.Replies.Skip(before),
        r => r.StateBatch?.Updates.Any(u => u.EntityId == IntroMaster.EntityId && u.Components.Any(c => c.Path?.Path != null)) == true);
    }

    [Fact]
    public void The_master_is_rooted_while_the_Herald_speaks_and_freed_when_the_fight_begins()
    {
      WalkTo(PastTheRing, seconds: 12);

      var rooted = _driver.ComponentsOf(IntroMaster.EntityId).ToList();
      var debuff = rooted.Last(c => c.Effects != null).Effects.Effects.Single();
      Assert.Equal((LocalZone.ImmobilizedEffectId, true), (debuff.EffectId, debuff.Debuff));
      Assert.Equal(0f, rooted.Last(c => c.Speed != null).Speed.Speed);

      _driver.Run(IntroStory.RiftToHeraldSeconds + IntroStory.HeraldToSpeechSeconds + 0.2);
      Answer(IntroHerald.WhoAreYouTopic);
      Answer(IntroHerald.WhereIsDoertheTopic);

      var freed = _driver.ComponentsOf(IntroMaster.EntityId).ToList();
      Assert.Empty(freed.Last(c => c.Effects != null).Effects.Effects);
      Assert.Equal(IntroMaster.Speed, freed.Last(c => c.Speed != null).Speed.Speed);
    }

    [Fact]
    public void The_Herald_walks_out_of_the_great_rift_and_stands_in_his_place_before_he_speaks()
    {
      WalkTo(PastTheRing, seconds: 12);
      _driver.Run(IntroStory.RiftToHeraldSeconds + IntroStory.HeraldToSpeechSeconds + 0.2);

      var herald = _driver.ComponentsOf(IntroHerald.EntityId).ToList();
      var first = herald.First(c => c.Position != null).Position.Position;
      Assert.Equal(IntroHerald.RiftTile, ((int)first.X, (int)first.Y));
      var stop = herald.Last(c => c.Path?.StopPosition != null).Path.StopPosition;
      Assert.Equal(IntroHerald.Tile, ((int)stop.X, (int)stop.Y));
      var arrived = _driver.Replies.FindIndex(r => r.StateBatch?.Updates.Any(u =>
        u.EntityId == IntroHerald.EntityId && u.Components.Any(c => c.Path?.StopPosition != null)) == true);
      var spoke = _driver.Replies.FindIndex(r => r.Conversation?.SpeakerEntityId == IntroHerald.EntityId);
      Assert.InRange(arrived, 0, spoke);
    }

    [Fact]
    public void The_Herald_steps_out_speaks_and_the_question_for_Doerthe_begins_the_fight()
    {
      WalkTo(PastTheRing, seconds: 12);
      _driver.Run(IntroStory.RiftToHeraldSeconds + IntroStory.HeraldToSpeechSeconds + 0.2);

      var herald = _driver.ComponentsOf(IntroHerald.EntityId).ToList();
      Assert.Equal(IntroHerald.BestiaId, herald.Single(c => c.Visual != null).Visual.Id);
      var greeting = _driver.Conversations.Last();
      Assert.Equal((IntroHerald.EntityId, "INTRO_HERALD_GREETING"), (greeting.SpeakerEntityId, greeting.Speech.Key));
      Assert.Contains("herald_1", _driver.Cues);

      Answer(IntroHerald.WhoAreYouTopic);
      Assert.Equal("INTRO_HERALD_UNMAKING", _driver.Conversations.Last().Speech.Key);
      Assert.False(_driver.Zone.Story.FightHasBegun);

      Answer(IntroHerald.WhereIsDoertheTopic);
      Assert.True(_driver.Zone.Story.FightHasBegun);
      Assert.Equal(IntroStory.Cues.FightBegins, _driver.Cues.Last());
    }

    private void WalkTo(Vec3 target, double seconds)
    {
      var move = new MoveEntity { EntityId = IntroMaster.EntityId };
      move.Waypoints.Add(target);
      _driver.Send(new Envelope { MoveEntity = move });
      _driver.Run(seconds);
    }

    private void Answer(int topic) => _driver.Send(new Envelope
    {
      ConversationChoice = new ConversationChoiceCMSG { EntityId = IntroHerald.EntityId, TopicId = topic }
    });
  }
}
