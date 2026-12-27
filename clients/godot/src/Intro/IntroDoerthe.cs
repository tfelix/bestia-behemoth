using System.Collections.Generic;
using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>One answer the player may give: the topic it sends back, the line it reads, and what follows it.</summary>
  public sealed record IntroAnswer(int TopicId, string LineKey, OptionKind Kind = OptionKind.Talk);

  /// <summary>One thing a speaker says, the answers the player may give to it, and the voice cue it is spoken with.</summary>
  public sealed record IntroTalk(string SpeechKey, IReadOnlyList<IntroAnswer> Answers, string Voice = null);

  /// <summary>
  /// Dörthe, the player's girlfriend: where she works, how she looks, and what she says. She is drawn as a master,
  /// the only body the game has for a woman.
  /// </summary>
  public static class IntroDoerthe
  {
    public const ulong EntityId = 900_002;

    /// <summary>The note she leaves where she stood when the world breaks.</summary>
    public const ulong NoteEntityId = 900_003;
    public const string Name = "Dörthe";

    /// <summary>At the field's northern edge, where the player sees her on the way out of the house.</summary>
    public static readonly (int X, int Y) Tile = (IntroLayout.Field.CentreX, IntroLayout.Field.Top - 2);

    public const int RatsTopic = 1;
    public const int DreamTopic = 2;
    public const int SleptWellTopic = 3;
    public const int WoodTopic = 4;
    public const int OnMyWayTopic = 5;

    /// <summary>The field rats, the market, and how the player slept.</summary>
    public static readonly IntroTalk Greeting = new("INTRO_DOERTHE_GREETING",
      new[] { new IntroAnswer(RatsTopic, "INTRO_DOERTHE_ANSWER_RATS") });

    private static readonly IntroTalk Market = new("INTRO_DOERTHE_MARKET", new[]
    {
      new IntroAnswer(DreamTopic, "INTRO_DOERTHE_ANSWER_DREAM"),
      new IntroAnswer(SleptWellTopic, "INTRO_DOERTHE_ANSWER_SLEPT_WELL")
    });

    private static readonly IntroAnswer WillFetchWood = new(WoodTopic, "INTRO_DOERTHE_ANSWER_WOOD", OptionKind.End);

    private static readonly IntroTalk WoodAfterDream = new("INTRO_DOERTHE_WOOD_AFTER_DREAM", new[] { WillFetchWood });
    private static readonly IntroTalk WoodAfterSleep = new("INTRO_DOERTHE_WOOD_AFTER_SLEEP", new[] { WillFetchWood });

    /// <summary>What she says once she has asked for the wood.</summary>
    public static readonly IntroTalk Reminder = new("INTRO_DOERTHE_REMINDER",
      new[] { new IntroAnswer(OnMyWayTopic, "INTRO_DOERTHE_ANSWER_ON_MY_WAY", OptionKind.End) });

    /// <summary>What she says to an answer, or null when the answer ends the talk.</summary>
    public static IntroTalk After(int topicId) => topicId switch
    {
      RatsTopic => Market,
      DreamTopic => WoodAfterDream,
      SleptWellTopic => WoodAfterSleep,
      _ => null
    };

    public static MasterVisualComponentSMSG Visual() => new()
    {
      Name = Name,
      Body = BodyType.BodyF1,
      Face = Face._1,
      Hair = Hairstyle.Hair1,
      SkinColor = new Color { R = 236, G = 196, B = 160 },
      HairColor = new Color { R = 176, G = 96, B = 44 }
    };

    /// <summary>The same clothes the player finds in the chest.</summary>
    public static WornGearComponentSMSG WornGear()
    {
      var gear = new WornGearComponentSMSG();
      gear.Items.Add(new WornItem { Slot = IntroBags.ArmorSlot, ItemId = IntroBags.NoviceDress.ItemId });
      return gear;
    }
  }
}
