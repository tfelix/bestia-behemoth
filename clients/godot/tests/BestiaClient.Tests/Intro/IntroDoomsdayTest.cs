using System.Linq;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>The world breaks once the firewood is gathered: the sky, the quake, the scream, and Dörthe's note.</summary>
  public class IntroDoomsdayTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();

    [Fact]
    public void The_sky_turns_to_doom_under_a_thunderstorm_once_the_firewood_is_gathered()
    {
      Assert.DoesNotContain(_driver.Replies, r => r.Weather?.DoomKind == "VOID_TEAR");

      _driver.GatherTheFirewood();

      var weather = _driver.Replies.Last(r => r.Weather != null).Weather;
      Assert.Equal(WeatherKind.WeatherThunderstorm, weather.Kind);
      Assert.Equal("VOID_TEAR", weather.DoomKind);
      Assert.True(weather.DoomLevel > 0);
    }

    [Fact]
    public void The_ground_quakes_a_scream_follows_and_the_master_cries_out()
    {
      _driver.GatherTheFirewood();
      Assert.Equal(IntroStory.Cues.Quake, _driver.Cues.Last());

      _driver.Run(2.1);

      Assert.Equal(new[] { IntroStory.Cues.Quake, IntroStory.Cues.Scream }, _driver.Cues.SkipWhile(c => c != IntroStory.Cues.Quake));
      Assert.Equal("INTRO_THOUGHT_WHATS_HAPPENING", _driver.SpokenKeys.Last());
    }

    [Fact]
    public void Doerthe_is_gone_and_her_note_lies_where_she_stood()
    {
      _driver.GatherTheFirewood();

      var doerthe = _driver.Replies.Where(r => r.StateBatch != null).SelectMany(r => r.StateBatch.Updates)
        .Last(u => u.EntityId == IntroDoerthe.EntityId);
      Assert.Equal(VanishKind.Gone, doerthe.Vanish.Kind);

      var note = _driver.ComponentsOf(IntroDoerthe.NoteEntityId).ToList();
      Assert.Equal(IntroBags.Note.ItemId, (uint)note.Single(c => c.Visual != null).Visual.Id);
      Assert.Equal(IntroDoerthe.Tile.Y, note.Single(c => c.Position != null).Position.Position.Y);

      var spokenBefore = _driver.Conversations.Count();
      _driver.Send(new Envelope { InteractEntity = new InteractEntityCMSG { EntityId = IntroDoerthe.EntityId } });
      Assert.Equal(spokenBefore, _driver.Conversations.Count());
    }

    [Fact]
    public void Until_the_note_is_read_the_way_north_waits_for_Doerthe()
    {
      _driver.GatherTheFirewood();
      _driver.Run(3.0);

      _driver.Zone.Story.OnGateRefused(IntroStory.ArenaPath);

      Assert.Equal("INTRO_THOUGHT_FIND_DOERTHE_FIRST", _driver.SpokenKeys.Last());
      Assert.NotNull(_driver.Zone.Story.ClosedGateAt(IntroLayout.NorthPath.CentreX, IntroStory.ArenaPath.Tiles.Top));
    }

    [Fact]
    public void Reading_her_note_opens_the_way_north()
    {
      _driver.GatherTheFirewood();

      _driver.Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroDoerthe.NoteEntityId } });
      _driver.Run(1.1);

      Assert.Equal("INTRO_NOTE", _driver.Replies.Last(r => r.Readable != null).Readable.Text.Key);
      Assert.Null(_driver.Zone.Story.ClosedGateAt(IntroLayout.NorthPath.CentreX, IntroStory.ArenaPath.Tiles.Top));
      Assert.Equal("INTRO_THOUGHT_AFTER_HER", _driver.SpokenKeys.Last());
    }

    [Fact]
    public void The_note_can_be_read_again_from_the_bag()
    {
      _driver.GatherTheFirewood();
      _driver.Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroDoerthe.NoteEntityId } });

      _driver.Send(new Envelope { UseItem = new UseItemCMSG { PlayerItemId = IntroBags.Note.PlayerItemId } });

      Assert.Equal(2, _driver.Replies.Count(r => r.Readable != null));
    }
  }
}
