namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The master chopping one tree: a swing every <see cref="SwingSeconds"/> until the tree is down or the master
  /// walks away, as the zone keeps swinging once an attack is ordered.
  /// </summary>
  public sealed class IntroWoodcutter
  {
    /// <summary>prop-kinds.yml: a tree's max-hp.</summary>
    public const uint TreeHealth = 120;

    public const uint HatchetDamage = 30;
    public const double SwingSeconds = 1.0;

    /// <summary>The first swing lands a little after the order, as a swing takes a moment to wind up.</summary>
    private const double FirstSwingSeconds = 0.5;

    public ulong TreeId { get; }
    public uint Health { get; private set; } = TreeHealth;
    public bool IsFelled => Health == 0;

    private double _untilSwing = FirstSwingSeconds;

    public IntroWoodcutter(ulong treeId)
    {
      TreeId = treeId;
    }

    /// <summary>The damage swung this tick, or 0 if no swing landed.</summary>
    public uint Tick(double deltaSeconds)
    {
      if (IsFelled)
      {
        return 0;
      }

      _untilSwing -= deltaSeconds;
      if (_untilSwing > 0)
      {
        return 0;
      }

      _untilSwing += SwingSeconds;
      var damage = System.Math.Min(HatchetDamage, Health);
      Health -= damage;
      return damage;
    }
  }
}
