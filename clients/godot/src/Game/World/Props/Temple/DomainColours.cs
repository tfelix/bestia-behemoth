using Godot;

namespace BestiaBehemothClient.Game.World.Props.Temple
{
  /// <summary>One colour per god's domain, in the order of the server's worldgen <c>Domain</c>.</summary>
  public static class DomainColours
  {
    private static readonly Color[] Colours =
    {
      new(0.70f, 0.12f, 0.10f), // WAR
      new(0.92f, 0.52f, 0.66f), // LOVE
      new(0.16f, 0.15f, 0.17f), // DEATH
      new(0.95f, 0.76f, 0.20f), // SUN
      new(0.74f, 0.80f, 0.90f), // MOON
      new(0.45f, 0.70f, 0.95f), // SKY
      new(0.10f, 0.52f, 0.56f), // SEA
      new(0.86f, 0.74f, 0.42f), // HARVEST
      new(0.90f, 0.48f, 0.18f), // HEARTH
      new(0.14f, 0.24f, 0.62f), // WISDOM
      new(0.66f, 0.44f, 0.22f), // CRAFT
      new(0.22f, 0.58f, 0.28f), // TRADE
      new(0.50f, 0.22f, 0.62f), // TRICKERY
      new(0.66f, 0.88f, 0.66f), // HEALING
      new(0.20f, 0.36f, 0.18f), // HUNT
      new(0.30f, 0.22f, 0.50f), // FATE
      new(0.95f, 0.95f, 0.92f), // JUSTICE
      new(0.86f, 0.20f, 0.56f), // REVELRY
      new(0.08f, 0.10f, 0.26f), // NIGHT
    };

    /// <summary>Shared by every prop of one domain, so a temple district holds 19 materials at most.</summary>
    private static readonly StandardMaterial3D[] Materials = new StandardMaterial3D[Colours.Length];

    public static StandardMaterial3D MaterialOf(int domain)
    {
      var index = (int)((uint)domain % (uint)Colours.Length);

      return Materials[index] ??= new StandardMaterial3D { AlbedoColor = Colours[index], Roughness = 0.85f };
    }
  }
}
