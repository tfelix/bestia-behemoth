using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The Herald of the Tear: the boss that steps out of the rift at the stone circle, says the world is ending, and
  /// cannot be beaten. His blade is made of mana and drawn by the intro scene, so any species can stand in for him.
  /// </summary>
  public static class IntroHerald
  {
    public const ulong EntityId = 900_010;
    /// <summary>A text key: the dialog window translates its title.</summary>
    public const string Name = "INTRO_HERALD_NAME";

    /// <summary>The species he is drawn as: the bestia table's void sovereign.</summary>
    public const ulong BestiaId = 122;

    public const uint Level = 80;

    /// <summary>In tiles. He is too broad to stand right beside the master.</summary>
    public const int Reach = 2;

    /// <summary>Tiles per second out of the rift: he is at <see cref="Tile"/> by the time he speaks.</summary>
    public const float EntranceSpeed = 3.5f;

    /// <summary>He walks up to the beaten master in this time, however far off he stood, but never slower than he fights.</summary>
    public const double ApproachSeconds = 2.5;

    /// <summary>Tiles per second at the risen master, and thrown back into the rift.</summary>
    public const float RushSpeed = 3.5f;
    public const float ThrownSpeed = 24.0f;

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

    /// <summary>Where the stabbed master lies and gets up again: in front of him, with the rift behind.</summary>
    public static readonly (int X, int Y) MasterTile = (IntroLayout.CircleCentreX, IntroLayout.CircleCentreY + 11);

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
    public const int HerNameTopic = 13;
    public const int ItIsMineTopic = 14;

    public static readonly IntroTalk Greeting = new("INTRO_HERALD_GREETING",
      new[] { new IntroAnswer(WhoAreYouTopic, "INTRO_HERALD_ANSWER_WHO") }, "herald_1");

    private static readonly IntroTalk Unmaking = new("INTRO_HERALD_UNMAKING",
      new[] { new IntroAnswer(WhereIsDoertheTopic, "INTRO_HERALD_ANSWER_DOERTHE", OptionKind.End) }, "herald_2");

    /// <summary>Over the beaten master. The answer is what he stabs at.</summary>
    public static readonly IntroTalk LastWords = new("INTRO_HERALD_LAST_WORDS",
      new[] { new IntroAnswer(HerNameTopic, "INTRO_HERALD_ANSWER_HER_NAME", OptionKind.End) }, "herald_3");

    /// <summary>To the master who stands again with his mana in them.</summary>
    public static readonly IntroTalk Surprise = new("INTRO_HERALD_SURPRISE",
      new[] { new IntroAnswer(ItIsMineTopic, "INTRO_HERALD_ANSWER_MINE", OptionKind.End) }, "herald_4");

    /// <summary>What he says to an answer, or null when the answer ends the talk.</summary>
    public static IntroTalk After(int topicId) => topicId == WhoAreYouTopic ? Unmaking : null;
  }
}
