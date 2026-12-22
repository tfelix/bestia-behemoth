using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The Herald of the Tear: the boss that steps out of the rift at the stone circle, says the world is ending, and
  /// cannot be beaten. Drawn as the void sovereign, the biggest rift creature the bestia table has.
  /// </summary>
  public static class IntroHerald
  {
    public const ulong EntityId = 900_010;
    public const string Name = "The Herald";

    /// <summary>The bestia table's void sovereign.</summary>
    public const ulong BestiaId = 122;

    public const uint Level = 80;

    /// <summary>Tiles per second out of the rift: he is at <see cref="Tile"/> by the time he speaks.</summary>
    public const float EntranceSpeed = 3.5f;

    public const uint Health = 99_999;

    /// <summary>zone-server's <c>StaticEntityKind.RIFT_GATE</c> ordinal, drawn as a structure.</summary>
    public const ulong RiftGateKind = 101;

    /// <summary>The great rift in the circle, and the four smaller ones around it the creatures pour out of.</summary>
    public const ulong FirstRiftEntityId = 900_020;

    /// <summary>The blood-red sigil on the circle's stones, the rift's anchor.</summary>
    public const ulong SigilEntityId = 900_030;

    /// <summary>The client's EffectDB id of the summoning sigil decal.</summary>
    public const ulong SigilEffectId = 19;

    public static readonly (int X, int Y) SigilTile = (IntroLayout.CircleCentreX, IntroLayout.CircleCentreY);

    /// <summary>A little north of the circle's middle, so the Herald stands clear of it: both are dark violet.</summary>
    public static readonly (int X, int Y) RiftTile = (IntroLayout.CircleCentreX, IntroLayout.CircleCentreY - 3);

    /// <summary>Where he speaks: out of the rift and towards the player, who comes from the south and stops at the ring.</summary>
    public static readonly (int X, int Y) Tile = (IntroLayout.CircleCentreX, IntroLayout.CircleCentreY + 5);

    /// <summary>Where the four small rifts open, after the story's sketch.</summary>
    public static readonly (int X, int Y)[] PortalTiles =
    {
      (IntroLayout.CircleCentreX + 22, IntroLayout.CircleCentreY - 33),
      (IntroLayout.CircleCentreX - 31, IntroLayout.CircleCentreY - 7),
      (IntroLayout.CircleCentreX - 29, IntroLayout.CircleCentreY + 21),
      (IntroLayout.CircleCentreX + 42, IntroLayout.CircleCentreY + 22)
    };

    public const int WhoAreYouTopic = 11;
    public const int WhereIsDoertheTopic = 12;

    public static readonly IntroTalk Greeting = new("INTRO_HERALD_GREETING",
      new[] { new IntroAnswer(WhoAreYouTopic, "INTRO_HERALD_ANSWER_WHO") }, "herald_1");

    private static readonly IntroTalk Unmaking = new("INTRO_HERALD_UNMAKING",
      new[] { new IntroAnswer(WhereIsDoertheTopic, "INTRO_HERALD_ANSWER_DOERTHE", OptionKind.End) }, "herald_2");

    /// <summary>What he says to an answer, or null when the answer ends the talk.</summary>
    public static IntroTalk After(int topicId) => topicId == WhoAreYouTopic ? Unmaking : null;
  }
}
