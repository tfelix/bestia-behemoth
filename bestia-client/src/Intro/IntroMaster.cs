using Bnet;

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
    public const uint MaxMana = 40;
    public const uint Level = 1;

    public static Vec3 SpawnTile() => new()
    {
      X = IntroLayout.SpawnX,
      Y = IntroLayout.SpawnY,
      Z = IntroMap.GroundZ
    };

    public static MasterVisualComponentSMSG Visual() => new()
    {
      Name = Name,
      Body = BodyType.BodyM1,
      Face = Face._1,
      Hair = Hairstyle.Hair2,
      SkinColor = new Color { R = 224, G = 172, B = 130 },
      HairColor = new Color { R = 70, G = 45, B = 30 }
    };
  }
}
