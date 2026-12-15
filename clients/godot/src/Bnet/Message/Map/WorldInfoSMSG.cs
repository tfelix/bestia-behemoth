using Godot;

namespace BestiaBehemothClient.Bnet.Message.Map
{
  /// <summary>
  /// The world's identity, its extent, and the clock. Arrives once, right after authentication, before any
  /// chunk.
  /// </summary>
  /// <remarks>
  /// The world's geometry is <see cref="Game.World.WorldLayout"/>'s, not this message's: it never varies, and
  /// nothing here could adapt to it if it did. What remains is what genuinely differs between worlds - the
  /// extent, which <see cref="Game.World.ChunkWrap"/> turns into a chunk count, and the view radius, which is
  /// a server setting rather than a world's shape - plus the clock, and the one number this client is asked to
  /// compare against its own.
  ///
  /// <para>
  /// There is no seed here and there should not be. This client does not generate base terrain, so it has no
  /// use for one, and a seed is exactly what would let it precompute every ore deposit in the world.
  /// </para>
  /// </remarks>
  [GlobalClass]
  public partial class WorldInfoSMSG : MapSMSG
  {
    [Export] public string Name { get; set; } = "";

    /// <summary>The world's extent, in world-tier cells. A cell is <c>WorldLayout.CellSizeMetres</c>.</summary>
    [Export] public int WidthCells { get; set; }

    [Export] public int HeightCells { get; set; }

    /// <summary>
    /// The chunk encoding and block palette this server speaks, as one number.
    /// </summary>
    /// <remarks>
    /// Compared against <c>ChunkEngine.Version</c>. The server tracks the encoding, the palette and the
    /// generation pipeline separately because it has to invalidate them separately; this client either reads
    /// what arrives or must be updated, so it is told the one thing it can act on.
    /// </remarks>
    [Export] public uint ChunkEngineVersion { get; set; }

    /// <summary>
    /// Horizontal radius, in chunks from the player's own, of the view volume the server will stream.
    /// </summary>
    /// <remarks>
    /// Not geometry, so not in <see cref="Game.World.WorldLayout"/>: it is a server-side streaming setting,
    /// tuned per deployment. <c>ChunkStreamManager</c> turns it into the column count a finished load means,
    /// <c>2r + 1</c> each way clamped by the extent; the server enforces its own radius regardless.
    /// </remarks>
    [Export] public int ViewRadiusChunks { get; set; }

    /// <summary>
    /// Bestia-seconds elapsed since the world began, as of the moment this message was built.
    /// </summary>
    /// <remarks>
    /// An anchor rather than a reading. <c>WorldClock</c> runs it forward at <see cref="TimeSpeedFactor"/>,
    /// so the HUD ticks smoothly off one message per connection instead of one per second per player.
    ///
    /// <para>
    /// Elapsed time and not a wall-clock instant, deliberately: nothing here consults the local clock, so a
    /// machine whose date is wrong still shows the same in-game date as everyone else.
    /// </para>
    /// </remarks>
    [Export] public double WorldAgeBestiaSeconds { get; set; }

    /// <summary>How many times faster Bestia time runs than real time.</summary>
    [Export] public double TimeSpeedFactor { get; set; }

    /// <summary>
    /// What the calendar rolls over at.
    /// </summary>
    /// <remarks>
    /// Sent rather than compiled in, for the reason the block palette's ordinals are a stated wire format: a
    /// client carrying its own copy of these would go on displaying a plausible wrong date after the server's
    /// changed, which is the failure nobody reports.
    /// </remarks>
    [Export] public int HoursPerDay { get; set; }

    [Export] public int DaysPerMonth { get; set; }
    [Export] public int MonthsPerYear { get; set; }

    /// <summary>
    /// The four hours the day is cut at, splitting it into full night, dawn, full day and dusk.
    /// </summary>
    /// <remarks>
    /// <code>
    /// 00 ---- NightEnd -- DawnEnd ------------ DuskStart -- NightStart ---- 24
    ///   full night   |  dawn  |    full day      |   dusk   |  full night
    /// </code>
    /// Ordered <c>NightEnd &lt; DawnEnd &lt; DuskStart &lt; NightStart &lt; HoursPerDay</c>; only full night
    /// wraps midnight, because it is the two open ends of that ordering.
    ///
    /// <para>
    /// These arrive rather than a single "hours of night" because <c>DayNightCycle</c> evaluates the dawn and
    /// dusk ramps here, per frame - light level is not something a message could carry at that rate. A
    /// boolean would only have been enough for a light switch.
    /// </para>
    /// </remarks>
    [Export] public int NightEndHour { get; set; }

    [Export] public int DawnEndHour { get; set; }
    [Export] public int DuskStartHour { get; set; }
    [Export] public int NightStartHour { get; set; }

    public static WorldInfoSMSG FromProto(global::Protocol.WorldInfoSMSG proto)
    {
      return new WorldInfoSMSG
      {
        WorldAgeBestiaSeconds = proto.WorldAgeBestiaSeconds,
        TimeSpeedFactor = proto.TimeSpeedFactor,
        HoursPerDay = proto.HoursPerDay,
        DaysPerMonth = proto.DaysPerMonth,
        MonthsPerYear = proto.MonthsPerYear,
        NightEndHour = proto.NightEndHour,
        DawnEndHour = proto.DawnEndHour,
        DuskStartHour = proto.DuskStartHour,
        NightStartHour = proto.NightStartHour,
        Name = proto.Name,
        WidthCells = proto.WidthCells,
        HeightCells = proto.HeightCells,
        ChunkEngineVersion = proto.ChunkEngineVersion,
        ViewRadiusChunks = proto.ViewRadiusChunks
      };
    }

    public override string ToString()
    {
      var widthKm = WidthCells * Game.World.WorldLayout.CellSizeMetres / 1000.0;
      var heightKm = HeightCells * Game.World.WorldLayout.CellSizeMetres / 1000.0;

      return $"{Name} {widthKm:F0}x{heightKm:F0} km, chunk engine v{ChunkEngineVersion}, " +
             $"view radius {ViewRadiusChunks} chunks";
    }
  }
}
