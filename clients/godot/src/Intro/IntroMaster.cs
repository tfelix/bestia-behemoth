using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>The premade character the intro is played with.</summary>
  public static class IntroMaster
  {
    public const ulong MasterId = 1;
    public const ulong EntityId = 1;
    public const ulong AccountId = 1;

    /// <summary>The player has no name yet: they make their character only after the intro.</summary>
    public const string Name = "…";

    public const float Speed = 4.0f;
    public const uint MaxHealth = 120;

    /// <summary>A little short of full after the night, so the apple shows what eating does.</summary>
    public const uint WakeUpHealth = 95;
    public const uint MaxMana = 40;

    /// <summary>With the mana of the Herald's blade in them: ten times what a body like theirs holds.</summary>
    public const uint StolenMana = 400;

    public const uint Level = 1;

    public static Vec3 SpawnTile() => new()
    {
      X = IntroHouse.WakeUpTile.X,
      Y = IntroHouse.WakeUpTile.Y,
      Z = IntroMap.GroundZ
    };

    /// <summary>Nameless over the body: the name tag would show only the placeholder.</summary>
    public static MasterVisualComponentSMSG Visual() => new()
    {
      Name = "",
      Body = BodyType.BodyM1,
      Face = Face._1,
      Hair = Hairstyle.Hair2,
      SkinColor = new Color { R = 224, G = 172, B = 130 },
      HairColor = new Color { R = 70, G = 45, B = 30 }
    };
  }
}
