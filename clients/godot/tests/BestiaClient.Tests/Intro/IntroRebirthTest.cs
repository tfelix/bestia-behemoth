using System;
using System.Linq;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>After the fight: the Herald's blade, the master who gets up again, and Mana Eruption.</summary>
  public class IntroRebirthTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp()
      .AskTheHeraldForDoerthe().LoseTheFight();

    [Fact]
    public void The_Herald_walks_up_to_the_beaten_master_and_forms_his_blade_before_he_speaks()
    {
      for (var i = 0; !_driver.Cues.Contains(IntroStory.Cues.BladeForms) && i < 60; i++)
      {
        _driver.Run(0.1);
      }

      Assert.DoesNotContain("INTRO_HERALD_LAST_WORDS", _driver.SpokenKeys);
      var herald = _driver.ComponentsOf(IntroHerald.EntityId).ToList();
      var walk = herald.Last(c => c.Path?.StopPosition != null).Path.StopPosition;
      var master = _driver.ComponentsOf(IntroMaster.EntityId).ToList();
      var stoodAt = master.Last(c => c.Path?.StopPosition != null).Path.StopPosition;
      Assert.InRange(Math.Max(Math.Abs(walk.X - stoodAt.X), Math.Abs(walk.Y - stoodAt.Y)), 1, IntroHerald.Reach);

      _driver.Run(IntroStory.BladeToSpeechSeconds + 0.1);
      var words = _driver.Conversations.Last();
      Assert.Equal((IntroHerald.EntityId, "INTRO_HERALD_LAST_WORDS"), (words.SpeakerEntityId, words.Speech.Key));
      Assert.Equal(IntroHerald.HerNameTopic, words.Options.Single().TopicId);
    }

    [Fact]
    public void The_blade_kills_and_the_body_lies_alone_without_the_storm()
    {
      _driver.TakeTheBlade();

      Assert.Contains(IntroStory.Cues.Stab, _driver.Cues);
      var master = _driver.ComponentsOf(IntroMaster.EntityId).ToList();
      Assert.Equal(0u, master.Last(c => c.Health != null).Health.Current);
      Assert.False(master.Last(c => c.Dead != null).Dead.Removed);
      var lies = master.Last(c => c.Position != null).Position.Position;
      Assert.Equal(IntroHerald.MasterTile, ((int)lies.X, (int)lies.Y));

      Assert.All(new[] { IntroHerald.EntityId, IntroHerald.SigilEntityId, IntroHerald.FirstRiftEntityId },
        id => Assert.True(IsGone(id), $"entity {id} is still there"));
      Assert.Equal(0, _driver.Replies.Last(r => r.Weather != null).Weather.DoomLevel);
    }

    [Fact]
    public void The_master_stays_down_until_the_blade_is_absorbed_and_rises_once()
    {
      _driver.Zone.BladeAbsorbed();
      Assert.False(_driver.Zone.Story.MasterHasRisen);

      _driver.TakeTheBlade();
      _driver.Run(60.0);
      Assert.False(_driver.Zone.Story.MasterHasRisen);

      _driver.Zone.BladeAbsorbed();
      _driver.Zone.BladeAbsorbed();

      var master = _driver.ComponentsOf(IntroMaster.EntityId).ToList();
      Assert.True(master.Last(c => c.Dead != null).Dead.Removed);
      Assert.Equal(IntroMaster.MaxHealth, master.Last(c => c.Health != null).Health.Current);
      Assert.Equal(IntroMaster.StolenMana, master.Last(c => c.Mana != null).Mana.Current);
      Assert.Single(_driver.Cues, c => c == IntroStory.Cues.MasterRises);
      Assert.False(IsGone(IntroHerald.EntityId));
      Assert.False(IsGone(IntroHerald.FirstRiftEntityId));
      Assert.True(IsGone(IntroHerald.FirstRiftEntityId + 1));
    }

    [Fact]
    public void The_Herald_is_held_short_of_the_risen_master()
    {
      _driver.TakeTheBlade();
      _driver.Zone.BladeAbsorbed();
      _driver.Run(IntroStory.RiseToSpeechSeconds + 0.2);
      Assert.Equal("INTRO_HERALD_SURPRISE", _driver.Conversations.Last().Speech.Key);

      _driver.AnswerTheHerald(IntroHerald.ItIsMineTopic);
      _driver.Run(IntroStory.RushSeconds + 0.2);

      Assert.Equal(IntroStory.Cues.ManaHolds, _driver.Cues.Last());
      var held = _driver.ComponentsOf(IntroHerald.EntityId).Last(c => c.Path?.StopPosition != null).Path.StopPosition;
      Assert.InRange(held.Y, IntroHerald.Tile.Y + 1, IntroHerald.MasterTile.Y - 2);
    }

    [Fact]
    public void Mana_Eruption_works_once_and_only_when_the_Herald_is_held()
    {
      _driver.UseTheSkill();
      _driver.TakeTheBlade();
      _driver.UseTheSkill();
      Assert.False(_driver.Zone.Story.HasErupted);

      _driver.RiseAndHoldTheHerald();
      Assert.Equal(IntroStory.Cues.EruptionReady, _driver.Cues.Last());
      // Nothing hurries the player: the Herald is held until they use it.
      _driver.Run(60.0);
      Assert.False(_driver.Zone.Story.HasErupted);

      _driver.UseTheSkill();
      _driver.UseTheSkill();
      _driver.Run(1.0);

      Assert.Single(_driver.Cues, c => c == IntroStory.Cues.Eruption);
      Assert.True(_driver.Zone.Story.HasErupted);
      Assert.Equal(0u, _driver.ComponentsOf(IntroMaster.EntityId).Last(c => c.Mana != null).Mana.Current);
      Assert.True(IsGone(IntroHerald.EntityId));
    }

    private bool IsGone(ulong entityId) => _driver.Replies.Where(r => r.StateBatch != null)
      .SelectMany(r => r.StateBatch.Updates).Last(u => u.EntityId == entityId).Vanish != null;
  }
}
