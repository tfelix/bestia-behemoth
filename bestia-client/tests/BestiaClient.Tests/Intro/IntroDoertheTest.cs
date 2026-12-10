using System.Linq;
using BestiaBehemothClient.Intro;
using Bnet;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>Dörthe at the field: how she looks, what she says, and the way out of the home she opens.</summary>
  public class IntroDoertheTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks();

    [Fact]
    public void She_works_at_the_field_with_a_womans_body_and_her_name()
    {
      var components = _driver.ComponentsOf(IntroDoerthe.EntityId).ToList();
      var visual = components.Single(c => c.MasterVisual != null).MasterVisual;
      var at = components.Single(c => c.Position != null).Position.Position;

      Assert.Equal(BodyType.BodyF1, visual.Body);
      Assert.Equal(IntroDoerthe.Name, visual.Name);
      Assert.Equal(IntroLayout.Field.Top - 2, at.Y);
      Assert.True(IntroLayout.Home.Contains(at.X, at.Y));
    }

    [Fact]
    public void She_greets_the_master_and_asks_about_the_night_then_for_wood()
    {
      _driver.Send(new Envelope { InteractEntity = new InteractEntityCMSG { EntityId = IntroDoerthe.EntityId } });
      var greeting = _driver.Conversations.Last();
      Assert.Equal(IntroDoerthe.EntityId, greeting.SpeakerEntityId);
      Assert.Equal(IntroDoerthe.Name, greeting.SpeakerName);
      Assert.Equal("INTRO_DOERTHE_GREETING", greeting.Speech.Key);

      _driver.Answer(IntroDoerthe.RatsTopic);
      var market = _driver.Conversations.Last();
      Assert.Equal("INTRO_DOERTHE_MARKET", market.Speech.Key);
      Assert.Equal(new[] { IntroDoerthe.DreamTopic, IntroDoerthe.SleptWellTopic }, market.Options.Select(o => o.TopicId));

      _driver.Answer(IntroDoerthe.SleptWellTopic);
      var wood = _driver.Conversations.Last();
      Assert.Equal("INTRO_DOERTHE_WOOD_AFTER_SLEEP", wood.Speech.Key);
      Assert.Equal(OptionKind.End, wood.Options.Single().Kind);
    }

    [Fact]
    public void Agreeing_to_fetch_wood_opens_the_way_out_and_points_west()
    {
      Assert.NotNull(_driver.Zone.Story.ClosedGateAt(IntroStory.HomeExit.Tiles.Left, IntroLayout.WestPath.CentreY));

      _driver.AgreeToFetchWoodForDoerthe();
      _driver.Run(1.0);

      Assert.Null(_driver.Zone.Story.ClosedGateAt(IntroStory.HomeExit.Tiles.Left, IntroLayout.WestPath.CentreY));
      Assert.Equal("INTRO_THOUGHT_FOREST", _driver.SpokenKeys.Last());
    }

    /// <summary>The client's walk prediction stops where the zone's walk does, so a click past the way out never snaps back.</summary>
    [Fact]
    public void The_client_is_told_the_way_out_is_closed_until_she_asks_for_wood()
    {
      var (x, y) = (IntroStory.HomeExit.Tiles.Left, IntroLayout.WestPath.CentreY);
      Assert.True(_driver.Zone.RefusesStepOnto(x, y));
      Assert.False(_driver.Zone.RefusesStepOnto(x + 1, y));

      _driver.AgreeToFetchWoodForDoerthe();

      Assert.False(_driver.Zone.RefusesStepOnto(x, y));
    }

    [Fact]
    public void Once_she_has_asked_she_only_reminds_the_master()
    {
      _driver.AgreeToFetchWoodForDoerthe();

      _driver.Send(new Envelope { Interact = new InteractCMSG { EntityId = IntroDoerthe.EntityId } });

      Assert.Equal("INTRO_DOERTHE_REMINDER", _driver.Conversations.Last().Speech.Key);
    }
  }
}
