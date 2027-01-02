using BestiaBehemothClient.Bnet;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Bnet.Message.Map;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Turns the server's weather into the handful of numbers the shaders and the scene actually want.
  /// </summary>
  /// <remarks>
  /// <c>WeatherSMSG</c> carries a kind, an intensity, a cloud cover, a wind and a temperature. What a shader
  /// needs is how wet the ground is and how much snow is lying, which are not the same thing - they are what
  /// the weather has *done* rather than what it is doing. What the scene needs is a third thing again: how
  /// hard it is falling *now*.
  ///
  /// <para>
  /// <b>That difference is the whole reason this class exists rather than a line in a shader.</b> Ground does
  /// not dry the instant rain stops, and snow does not vanish when it stops falling, so both are integrated
  /// over time and with different rates in each direction. A shader reading intensity directly would have
  /// puddles appear and disappear with the cloud cover. Precipitation runs on its own, much shorter constants
  /// for the mirror-image reason: particles driven off the accumulated value would keep raining for three
  /// minutes after the cloud had gone.
  /// </para>
  ///
  /// <para>
  /// The ground values go to global shader parameters rather than to the terrain material, so that water,
  /// foliage and anything else added later reads the same numbers instead of keeping its own copy - and so
  /// they can be driven by hand from Project Settings while there is no server to ask. The sky values are
  /// plain properties instead, polled per frame by <c>environment.gd</c>, <c>cloud_shadows.gd</c> and
  /// <c>precipitation.gd</c>, the way <see cref="WorldClock"/>'s light level already is: they change every
  /// frame, so a signal would fire every frame and save nobody anything.
  /// </para>
  ///
  /// <para>
  /// <see cref="Wind"/> is the one value that is both, and that is not a hedge. <c>cloud_shadows.gd</c> reads
  /// the property and integrates it into a drift; <c>grass.gdshader</c> reads the global, because it runs per
  /// vertex on every plant in the view and there is no path from GDScript to a MultiMesh's vertex shader
  /// short of a per-kind material uniform pushed on every weather message.
  /// </para>
  ///
  /// <para>
  /// <see cref="WeatherLook"/> holds the decisions - which kind means rain, how grey a sky goes. This holds
  /// the smoothing and the plumbing. It is forwarded field by field for the reason <see cref="WorldClock"/>
  /// forwards <see cref="WorldClock.SunriseHour"/>: a struct is not one of Godot's Variant types and cannot
  /// cross into GDScript.
  /// </para>
  ///
  /// <para>
  /// Attached the same way <c>ChunkStreamManager</c> is, and for the same reason: it has to outlive the Game
  /// scene, because weather arrives whenever the server feels like sending it.
  /// </para>
  /// </remarks>
  [GlobalClass]
  public partial class WeatherState : Node
  {
    private static readonly StringName WetnessParameter = "weather_wetness";
    private static readonly StringName Snow = "weather_snow";
    private static readonly StringName Temperature = "weather_temperature";
    private static readonly StringName RainParameter = "weather_rain";
    private static readonly StringName SnowLineParameter = "weather_snow_line";
    private static readonly StringName SnowFullParameter = "weather_snow_full";

    /// <summary>The sky's greyness, published for the water, which turns grey under a storm sky.</summary>
    private static readonly StringName OvercastParameter = "weather_overcast";

    /// <summary>A snow line no terrain reaches, which is how "no snow lying anywhere" reaches the shaders.</summary>
    private const float NoSnowLine = 1.0e6f;

    // Wetness or falling snow that turns the object overlay on, and lower, off again: hysteresis, so a
    // value resting on one threshold does not toggle a draw per object every frame.
    private const float OverlayOnAbove = 0.03f;
    private const float OverlayOffBelow = 0.01f;

    /// <summary>
    /// The same vector <see cref="Wind"/> reports, as a global shader parameter.
    /// </summary>
    /// <remarks>
    /// Published as well as exposed, rather than instead of, because the two have different readers. The
    /// property is polled per frame by <c>cloud_shadows.gd</c>, which integrates it into a drift; the global
    /// is read by <c>grass.gdshader</c>, which is a vertex shader on every plant in the view and has no way
    /// to be handed anything from GDScript at all.
    /// </remarks>
    private static readonly StringName WindParameter = "weather_wind";

    /// <summary>
    /// How far the gust field has been carried downwind, in metres, in Godot's axes.
    /// </summary>
    /// <remarks>
    /// <b>Integrated here rather than derived from <c>TIME</c> in the shader, and that is a bug fix.</b> The
    /// obvious form for a wave travelling downwind is <c>sin(dot(p, dir) - speed * TIME)</c>, and it is wrong
    /// whenever the speed is itself changing: differentiate it and the apparent rate is not <c>speed</c> but
    /// <c>speed + TIME * dspeed/dt</c>. <c>TIME</c> is seconds since the process started, so the error scales
    /// with how long the client has been open.
    ///
    /// <para>
    /// That is exactly the shape of the symptom it caused. This node is part of the <c>ConnectionManager</c>
    /// autoload's scene, so it exists from launch, but the first weather does not arrive until the player authenticates - minutes of
    /// menu later. A wind ramping to 6 m/s over <see cref="WindSeconds"/> at <c>TIME</c> = 120 s made the grass
    /// whip at ten times the speed it should, decaying over the following seconds as the ramp flattened.
    /// </para>
    ///
    /// <para>
    /// <b>Metres and not radians, which is the second half of the same bug and much the louder half.</b> A
    /// scalar phase only says how far a wave has advanced <i>along the current bearing</i>, so the shader had
    /// to supply the bearing itself - and a plane wave oriented by the bearing is pinned to the world origin,
    /// which means turning the wind sweeps the whole field about a point up to 90 km away. See
    /// <c>grass.gdshader</c> for the arithmetic; the symptom was grass whipping for a minute and a half after
    /// every <c>/date</c> and, more quietly, after every weather heartbeat. A displacement carries the
    /// bearing in itself and needs no pivot, so the field slides instead of pivoting.
    /// </para>
    ///
    /// <para>
    /// Not wrapped, unlike the phase it replaces, and it no longer needs to be: the shader folds it into one
    /// period with <c>fract</c>, so nothing downstream cares how large it grows, and the wrap would have had
    /// to be a whole number of the material's own periods to be invisible - a constant shared across two
    /// languages, for no gain. Accumulated in double because a float32 step at a million metres is a fair
    /// fraction of the tens of centimetres a frame adds, and a long session in a stiff wind gets there.
    /// <c>cloud_shadows.gd</c>'s <c>_drift</c> is the same integral, unwrapped for the same reason.
    /// </para>
    /// </remarks>
    private static readonly StringName GustDriftParameter = "weather_gust_drift";

    /// <summary>
    /// How long the ground takes to respond, in seconds, getting wetter and then drying again.
    /// </summary>
    /// <remarks>
    /// Asymmetric on purpose, and by a lot. Rain soaks in over about the time it takes to notice it is raining;
    /// what is left afterwards is a slick that takes minutes to go, which is the part that makes a shower feel
    /// like it happened rather than like a light switch.
    /// </remarks>
    [Export] public float WettingSeconds { get; set; } = 20.0f;

    [Export] public float DryingSeconds { get; set; } = 180.0f;

    /// <summary>Snow settles about as fast as rain wets, and lingers far longer once it has.</summary>
    [Export] public float SnowfallSeconds { get; set; } = 45.0f;

    [Export] public float ThawSeconds { get; set; } = 300.0f;

    /// <summary>How long a moving snow line takes to settle where the server put it.</summary>
    [Export] public float SnowLineSeconds { get; set; } = 30.0f;

    /// <summary>Air temperature follows the region rather than integrating, so it only needs smoothing.</summary>
    [Export] public float TemperatureSeconds { get; set; } = 10.0f;

    /// <summary>
    /// How long the sky takes to change its mind, in seconds: the rate at which precipitation starts and stops.
    /// </summary>
    /// <remarks>
    /// Short, and symmetric, which is the opposite of the ground constants above and deliberately so. Rain
    /// stopping is an event the player watches happen over a few seconds; the ground drying afterwards is
    /// not. Long enough that a message arriving does not switch the rain on like a tap, short enough that a
    /// shower passing overhead reads as a shower passing overhead.
    /// </remarks>
    [Export] public float SkySeconds { get; set; } = 5.0f;

    /// <summary>
    /// How long the wind takes to swing round, in seconds. The bearing only - see <see cref="WindSpeedSeconds"/>.
    /// </summary>
    /// <remarks>
    /// Slower than the sky, because the cloud shadows drift on it: a wind that turned in five seconds would
    /// wheel the whole shadow field round in front of the player.
    /// </remarks>
    [Export] public float WindSeconds { get; set; } = 12.0f;

    /// <summary>
    /// How long the wind takes to get up, in seconds.
    /// </summary>
    /// <remarks>
    /// A quarter of <see cref="WindSeconds"/>, and the two are separate because they are different events. The
    /// bearing backing round is weather - slow, and carrying the cloud shadows with it. A gust arriving is
    /// something the player watches happen, and a meadow that took twelve seconds to notice a squall read as
    /// the message having been missed rather than as the wind taking its time.
    ///
    /// <para>
    /// Splitting them is also what lets the wind be smoothed in polar form at all, which fixes a fault of its
    /// own: see <see cref="WindSmoothing"/>.
    /// </para>
    /// </remarks>
    [Export] public float WindSpeedSeconds { get; set; } = 3.0f;

    /// <summary>
    /// Ignores the server and renders the weather set below.
    /// </summary>
    /// <remarks>
    /// The remaining Debug properties do nothing while this is off. Here because every one of these effects
    /// is a look that has to be judged by eye, and the alternative is waiting for the world to produce a
    /// blizzard: the weather field is a pure function of (seed, region, time), so reaching a particular sky
    /// otherwise means scrubbing the calendar with <c>/date</c> until one turns up.
    /// </remarks>
    [Export] public bool DebugOverrideEnabled { get; set; }

    [Export] public WeatherSMSG.Kind DebugKind { get; set; } = WeatherSMSG.Kind.Clear;

    [Export(PropertyHint.Range, "0,1,0.01")] public float DebugIntensity { get; set; } = 0.6f;

    [Export(PropertyHint.Range, "0,1,0.01")] public float DebugCloudCover { get; set; } = 0.7f;

    [Export(PropertyHint.Range, "0,40,0.1")] public float DebugWindSpeed { get; set; } = 8.0f;

    [Export(PropertyHint.Range, "-180,180,1")] public float DebugWindDirectionDegrees { get; set; }

    [Export(PropertyHint.Range, "-40,45,0.5")] public float DebugTemperatureCelsius { get; set; } = 15.0f;

    [Export(PropertyHint.Range, "0,1,0.01")] public float DebugGroundWetness { get; set; }

    /// <summary>World heights where snow lies in patches and in full. Above all terrain means no snow.</summary>
    [Export(PropertyHint.Range, "-500,6000,10")] public float DebugSnowLine { get; set; } = 6000.0f;

    [Export(PropertyHint.Range, "-500,6000,10")] public float DebugSnowFull { get; set; } = 6000.0f;

    /// <summary>The mana tier while the Debug knobs are in charge, 0 Calm to 7 Burn.</summary>
    [Export(PropertyHint.Range, "0,7,1")] public int DebugManaTier { get; set; }

    /// <summary>The doomsday while the Debug knobs are in charge, such as <c>VOID_TEAR</c>; empty for none.</summary>
    [Export] public string DebugDoomKind { get; set; } = string.Empty;

    /// <summary>How strongly the doomsday is felt while the Debug knobs are in charge, 0 to 4.</summary>
    [Export(PropertyHint.Range, "0,4,1")] public int DebugDoomLevel { get; set; }

    private int _manaTier;
    private float _manaMood;
    private string _doomKind = string.Empty;
    private int _doomLevel;
    private float _doomMood;
    private float _moteRate;
    private float _manaHum;

    private float _wetness;
    private float _snow;
    private float _temperature = 15.0f;

    private float _wetnessTarget;
    private float _snowTarget;
    private float _temperatureTarget = 15.0f;

    // What the server replayed for the ground, in world units. The client's own wetness only ever adds to it.
    private float _groundWetness;
    private float _snowLineTarget = NoSnowLine;
    private float _snowFullTarget = NoSnowLine;
    private float _snowLine = NoSnowLine;
    private float _snowFull = NoSnowLine;

    // The last reading the server sent, kept raw so the look can be rebuilt when a Debug knob is turned.
    private WeatherSMSG.Kind _kind = WeatherSMSG.Kind.Clear;
    private float _intensity;
    private float _cloudCover;
    private float _windSpeed;
    private float _windDirection;

    private float _rainRate;
    private float _snowRate;
    private float _dustRate;
    private float _overcast;
    private float _visibility = 1.0f;
    private float _hazeTint;
    private float _mist;
    private Vector3 _wind = Vector3.Zero;

    // Gusts ride on top of the smoothed wind rather than inside it, or the speed smoothing irons them out.
    private float _gustiness;
    private double _gustClock;
    private Vector3 _gustedWind = Vector3.Zero;

    private readonly FastNoiseLite _gustNoise = new()
    {
      NoiseType = FastNoiseLite.NoiseTypeEnum.Simplex,
      Frequency = GustsPerSecond
    };

    private const float GustsPerSecond = 0.25f;

    /// <summary>
    /// The wind as the rendering server last heard it, which is what decides whether a publish is due.
    /// </summary>
    /// <remarks>
    /// A second copy rather than testing <see cref="_gustedWind"/> against its own new value, because that value has
    /// to be committed either way - see <see cref="_Process"/>. Starts at a deliberately impossible vector so
    /// that the first frame always publishes: the project setting's default is a light breeze, not zero, and
    /// a client that started in a dead calm would otherwise leave it standing.
    /// </remarks>
    private Vector3 _publishedWind = new(float.NaN, float.NaN, float.NaN);

    private float _publishedRainRate = float.NaN;

    private float _publishedOvercast = float.NaN;

    /// <summary>See <see cref="GustDriftParameter"/>. Metres, unwrapped, and doubles so it stays smooth.</summary>
    private double _gustDriftX;

    private double _gustDriftZ;

    /// <summary>
    /// Whether a reading has ever arrived, which is what decides between settling and transitioning.
    /// </summary>
    /// <remarks>
    /// The smoothing here is for weather <i>changing</i>, and every constant is chosen against that: five
    /// seconds for a shower starting, three minutes for ground to dry, twelve for the wind to swing round.
    /// None of them means anything for the first reading, because there is no previous sky to come from - the
    /// weather in a region was already happening before the player logged into it.
    ///
    /// <para>
    /// Left ramping, the first minute of every session was a lie in the player's favour or against it: walking
    /// into a downpour on dry ground that then slowly darkened, or a dead calm that gradually picked up. See
    /// <see cref="Settle"/>.
    /// </para>
    /// </remarks>
    private bool _seeded;

    private bool _attached;

    /// <summary>What the sky is doing, unsmoothed. Its look changes over time; its identity does not.</summary>
    public WeatherSMSG.Kind Kind
    {
      get { return DebugOverrideEnabled ? DebugKind : _kind; }
    }

    /// <summary>How hard rain is falling right now, 0 to 1. Zero unless it is actually raining.</summary>
    public float RainRate
    {
      get { return _rainRate; }
    }

    /// <summary>How wet the ground is, 0 to 1, smoothed. It outlasts the rain.</summary>
    public float Wetness
    {
      get { return _wetness; }
    }

    /// <summary>How hard snow is falling right now, 0 to 1.</summary>
    public float SnowRate
    {
      get { return _snowRate; }
    }

    /// <summary>How thick the airborne dust is right now, 0 to 1.</summary>
    public float DustRate
    {
      get { return _dustRate; }
    }

    /// <summary>How grey the sky is, 0 to 1. Not the reported cover - see <see cref="WeatherLook.Overcast"/>.</summary>
    public float Overcast
    {
      get { return _overcast; }
    }

    /// <summary>How far one can see, 1 on a clear day down to near zero in a whiteout.</summary>
    public float Visibility
    {
      get { return _visibility; }
    }

    /// <summary>
    /// Which way the weather is going and how fast, in metres per second, in Godot axes.
    /// </summary>
    /// <remarks>
    /// Smoothed speed and bearing apart, on <see cref="WindSpeedSeconds"/> and <see cref="WindSeconds"/> - see
    /// <see cref="WindSmoothing"/> for why the bearing is turned rather than lerped, and for the dead calm
    /// halfway through a reversal that the vector form used to pass through.
    ///
    /// <para>
    /// The server sends a bearing with zero pointing east and turning counter-clockwise, in its own XY. Y
    /// there is Z here (see <c>Vec3Convert</c>), so east is +X and the bearing turns toward +Z.
    /// </para>
    /// </remarks>
    public Vector3 Wind
    {
      get { return _gustedWind; }
    }

    /// <summary>Wind speed in metres per second, already carrying <see cref="WeatherLook.WindScale"/>.</summary>
    public float WindSpeed
    {
      get { return _gustedWind.Length(); }
    }

    /// <summary>Wind speed in metres per second as the server reported it, without any look multiplier.</summary>
    /// <remarks>
    /// For the HUD, which <i>reports</i> the weather rather than renders it. <see cref="WindSpeed"/> carries
    /// <see cref="WeatherLook.WindScale"/>, the exaggeration that makes a blizzard's grass whip; putting that
    /// number in front of the player would show a look decision as a measurement.
    ///
    /// <para>
    /// Unsmoothed, unlike everything around it, and for the same reason the clock does not tween between
    /// minutes: this is a reading rather than an appearance. Only the <i>direction</i> a readout draws needs
    /// the smoothed <see cref="Wind"/>, so that a turning wind sweeps its marker rather than jumping it.
    /// </para>
    /// </remarks>
    public float ReportedWindSpeed
    {
      get { return DebugOverrideEnabled ? DebugWindSpeed : _windSpeed; }
    }

    /// <summary>How much of the sunlight has become skylight - see <see cref="WeatherLook.Diffusion"/>.</summary>
    /// <remarks>
    /// This and the four below are the cover curves applied to the <b>smoothed</b> cover rather than read off
    /// <see cref="Look"/>, which is why <see cref="WeatherLook"/> carries a static form of each. A look is
    /// built from the raw reading and a reading is a step: read that way, the sun's disc crossed its whole
    /// range in a single frame while the sky that should have explained it eased over <see cref="SkySeconds"/>.
    /// <c>cloud_shadows.gd</c> already read <see cref="Overcast"/>, so the two halves of one effect ran on
    /// different clocks.
    ///
    /// <para>
    /// Everything still on <see cref="Look"/> below is a decision rather than a curve - which kind flashes,
    /// what colour its air goes - and a decision has nothing to smooth.
    /// </para>
    /// </remarks>
    public float Diffusion
    {
      get { return WeatherLook.DiffusionFor(_overcast); }
    }

    /// <summary>How strongly cloud shadows should read on the ground, 0 to 1, before the sun's height.</summary>
    public float ShadowStrength
    {
      get { return WeatherLook.ShadowStrengthFor(_overcast); }
    }

    /// <summary>What to multiply the sun's authored energy by.</summary>
    public float SunEnergyScale
    {
      get { return WeatherLook.SunEnergyScaleFor(_overcast); }
    }

    /// <summary>What to set the sun's <c>shadow_blur</c> to, so its shadows soften.</summary>
    public float SunShadowBlur
    {
      get { return WeatherLook.SunShadowBlurFor(_overcast); }
    }

    /// <summary>How much of the authored twilight colour survives, 0 to 1.</summary>
    public float TwilightScale
    {
      get { return WeatherLook.TwilightScaleFor(_overcast); }
    }

    /// <summary>Whether this sky flashes.</summary>
    public bool HasLightning
    {
      get { return Look().HasLightning; }
    }

    /// <summary>What colour the air goes, for the kinds whose air has a colour.</summary>
    public Color HazeColour
    {
      get { return Look().HazeColour; }
    }

    /// <summary>
    /// How strongly <see cref="HazeColour"/> has taken over, 0 to 1, already carrying the visibility.
    /// </summary>
    /// <remarks>
    /// Smoothed rather than read straight off the look, because it multiplies a colour: an unsmoothed step
    /// would swap the fog from grey to sand between one frame and the next.
    /// </remarks>
    public float HazeTint
    {
      get { return _hazeTint; }
    }

    /// <summary>How thick the mist, blown snow or sand over the ground is, 0 to 1, smoothed.</summary>
    public float Mist
    {
      get { return _mist; }
    }

    /// <summary>Whether anything is falling out of this sky right now.</summary>
    public bool IsPrecipitating
    {
      get { return _rainRate > 0.001f || _snowRate > 0.001f || _dustRate > 0.001f; }
    }

    /// <summary>How much of the mana mood grades the sky, 0 to 1, smoothed. See <see cref="ManaLook"/>.</summary>
    public float ManaMoodStrength
    {
      get { return _manaMood; }
    }

    /// <summary>The doomsday whose mood the sky may take, or empty. Not smoothed: its strength is.</summary>
    public string DoomKind
    {
      get { return DebugOverrideEnabled ? DebugDoomKind : _doomKind; }
    }

    /// <summary>How much of the doomsday's mood grades the sky, 0 to 1, smoothed. See <see cref="DoomLook"/>.</summary>
    public float DoomMoodStrength
    {
      get { return _doomMood; }
    }

    /// <summary>
    /// How thick the light motes are, 0 to 1, smoothed: the mana tier's or a mana storm's, whichever is more.
    /// </summary>
    public float MoteRate
    {
      get { return _moteRate; }
    }

    /// <summary>How loud the mana hum is, 0 to 1, smoothed.</summary>
    public float ManaHum
    {
      get { return _manaHum; }
    }

    /// <summary>Air temperature where the player stands, smoothed.</summary>
    public float TemperatureCelsius
    {
      get { return _temperature; }
    }

    /// <summary>
    /// The last reading as the server sent it, for what WEATHER_SENSE adds: the forecast and the mana field.
    /// Unsmoothed, because both are readouts rather than something the world is drawn with. Null before the
    /// first reading.
    /// </summary>
    public WeatherSMSG LastReading { get; private set; }

    public void Attach(BnetSocket socket)
    {
      if (socket == null)
      {
        GD.PushWarning("WeatherState has no BnetSocket; weather will stay at its defaults.");
        return;
      }

      socket.MessageReceived += OnMessageReceived;
      _attached = true;

      Publish();
    }

    public override void _ExitTree()
    {
      if (_attached)
      {
        // Nothing else holds this, and the socket outlives the scene.
        _attached = false;
      }
    }

    private void OnMessageReceived(ISMSG message)
    {
      if (message is not WeatherSMSG weather)
      {
        return;
      }

      LastReading = weather;
      _kind = weather.Weather;
      _intensity = weather.Intensity;
      _cloudCover = weather.CloudCover;
      _windSpeed = weather.WindSpeed;
      _windDirection = weather.WindDirection;
      _temperatureTarget = weather.TemperatureCelsius;
      _manaTier = weather.ManaTier;
      // A doomsday that fades keeps its kind, so its mood can ease out rather than vanish.
      if (weather.DoomKind != string.Empty)
      {
        _doomKind = weather.DoomKind;
      }
      _doomLevel = weather.DoomLevel;

      const float voxelSize = (float)WorldLayout.VoxelSizeMetres;
      _groundWetness = weather.GroundWetness;
      _snowLineTarget = weather.HasSnow ? weather.SnowLine * voxelSize : NoSnowLine;
      // Kept above the line, so a shader's smoothstep between the two never has a zero-width edge.
      _snowFullTarget = weather.HasSnow ? Mathf.Max(weather.SnowFull * voxelSize, _snowLineTarget + 1.0f) : NoSnowLine;

      if (_seeded)
      {
        return;
      }

      _seeded = true;
      Settle();
    }

    /// <summary>
    /// Jumps every smoothed value to what the current reading implies, with no transition.
    /// </summary>
    /// <remarks>
    /// Only ever called once, on the first reading - see <see cref="_seeded"/>. Every field here is one the
    /// smoothing in <see cref="_Process"/> would have converged to anyway; this only refuses to spend a minute
    /// getting there.
    ///
    /// <para>
    /// The gust drift is deliberately not among them. It is a clock rather than a state, so there is nothing
    /// for it to settle to.
    /// </para>
    /// </remarks>
    private void Settle()
    {
      var look = Look();

      _wetnessTarget = Mathf.Max(look.GroundWetRate, TargetGroundWetness());
      _snowTarget = look.SnowRate;

      _wetness = _wetnessTarget;
      _snow = _snowTarget;
      (_snowLine, _snowFull) = TargetSnowLine();
      _temperature = TargetTemperature();

      _rainRate = look.RainRate;
      _snowRate = look.SnowRate;
      _dustRate = look.DustRate;
      _overcast = look.Overcast;
      _visibility = look.Visibility;
      _hazeTint = look.HazeTint * (1.0f - look.Visibility);
      _mist = look.Mist;
      _wind = TargetWind(look);
      _gustiness = look.Gustiness;
      _gustedWind = _wind;

      var mana = ManaLook.For(TargetManaTier());
      _manaMood = mana.MoodStrength;
      _doomMood = DoomLook.MoodStrength(TargetDoomLevel());
      _moteRate = Mathf.Max(mana.MoteRate, look.MoteRate);
      _manaHum = mana.Hum;

      Publish();
    }

    public override void _Process(double delta)
    {
      var step = (float)delta;
      var look = Look();

      // Retargeted every frame rather than on message, so that turning a Debug knob in a running editor shows
      // up immediately - which is the only reason those knobs are worth having.
      _wetnessTarget = Mathf.Max(look.GroundWetRate, TargetGroundWetness());
      _snowTarget = look.SnowRate;

      var wetness = Approach(_wetness, _wetnessTarget, step, WettingSeconds, DryingSeconds);
      var (lineTarget, fullTarget) = TargetSnowLine();
      var snowLine = ApproachSnowLine(_snowLine, lineTarget, step);
      var snowFull = ApproachSnowLine(_snowFull, fullTarget, step);
      var snow = Approach(_snow, _snowTarget, step, SnowfallSeconds, ThawSeconds);
      var temperature = Approach(_temperature, TargetTemperature(), step, TemperatureSeconds, TemperatureSeconds);

      _rainRate = Approach(_rainRate, look.RainRate, step, SkySeconds, SkySeconds);
      _snowRate = Approach(_snowRate, look.SnowRate, step, SkySeconds, SkySeconds);
      _dustRate = Approach(_dustRate, look.DustRate, step, SkySeconds, SkySeconds);
      _overcast = Approach(_overcast, look.Overcast, step, SkySeconds, SkySeconds);
      _visibility = Approach(_visibility, look.Visibility, step, SkySeconds, SkySeconds);
      _hazeTint = Approach(_hazeTint, look.HazeTint * (1.0f - look.Visibility), step, SkySeconds, SkySeconds);
      _mist = Approach(_mist, look.Mist, step, SkySeconds, SkySeconds);

      // Polled by environment.gd, precipitation.gd and weather_audio.gd, so like the sky values they need no publish.
      var mana = ManaLook.For(TargetManaTier());
      _manaMood = Approach(_manaMood, mana.MoodStrength, step, SkySeconds, SkySeconds);
      _doomMood = Approach(_doomMood, DoomLook.MoodStrength(TargetDoomLevel()), step, SkySeconds, SkySeconds);
      _moteRate = Approach(_moteRate, Mathf.Max(mana.MoteRate, look.MoteRate), step, SkySeconds, SkySeconds);
      _manaHum = Approach(_manaHum, mana.Hum, step, SkySeconds, SkySeconds);

      // Assigned before the publish test below rather than after it, unlike the three that follow: this one is
      // read straight off the property every frame by cloud_shadows.gd, so holding it back on a frame that is
      // not worth publishing would stall the shadow drift rather than merely delay a shader parameter.
      _wind = WindSmoothing.Approach(_wind, TargetWind(look), step, WindSpeedSeconds, WindSeconds);
      _gustiness = Approach(_gustiness, look.Gustiness, step, SkySeconds, SkySeconds);
      _gustedWind = Gusted(_wind, delta);

      // Advanced and published every frame, unlike everything below it, because this one is a clock: holding it
      // back on a frame is not a saved round trip but a stalled animation.
      //
      // The whole vector, and not its length: this is where the wind's *bearing* enters the gust field. That
      // it enters as a displacement and never as an angle is the reason a turning wind now slides the field
      // instead of pivoting it about the world origin - see GustDriftParameter.
      _gustDriftX += _gustedWind.X * delta;
      _gustDriftZ += _gustedWind.Z * delta;

      RenderingServer.GlobalShaderParameterSet(
        GustDriftParameter, new Vector2((float)_gustDriftX, (float)_gustDriftZ));

      UpdateOverlay();

      // Only publish on a change worth a round trip to the rendering server - the values are stable for minutes
      // at a time and this runs every frame. The sky values above are read as properties and need no publish.
      if (Mathf.IsEqualApprox(wetness, _wetness) &&
          Mathf.IsEqualApprox(snow, _snow) &&
          Mathf.IsEqualApprox(snowLine, _snowLine) &&
          Mathf.IsEqualApprox(snowFull, _snowFull) &&
          Mathf.IsEqualApprox(_rainRate, _publishedRainRate) &&
          Mathf.IsEqualApprox(_overcast, _publishedOvercast) &&
          Mathf.IsEqualApprox(temperature, _temperature) &&
          _gustedWind.IsEqualApprox(_publishedWind))
      {
        return;
      }

      _wetness = wetness;
      _snow = snow;
      _snowLine = snowLine;
      _snowFull = snowFull;
      _temperature = temperature;

      Publish();
    }

    /// <summary>The look for the current reading, or for the Debug knobs when they are in charge.</summary>
    private WeatherLook Look()
    {
      if (DebugOverrideEnabled)
      {
        return WeatherLook.For(DebugKind, DebugIntensity, DebugCloudCover);
      }

      return WeatherLook.For(_kind, _intensity, _cloudCover);
    }

    /// <summary>Lets every mesh under <paramref name="root"/> get wet and snowy. For GDScript callers.</summary>
    public void ExposeToWeather(Node root, bool moving)
    {
      WeatherOverlay.Register(root, moving);
    }

    /// <summary>Keeps every prop under <paramref name="root"/> dry. For GDScript callers.</summary>
    public void KeepDry(Node root)
    {
      WeatherOverlay.KeepDry(root);
    }

    private void UpdateOverlay()
    {
      var threshold = WeatherOverlay.Active ? OverlayOffBelow : OverlayOnAbove;
      var marked = _wetness > threshold || _snow > threshold || _snowLine < NoSnowLine;

      WeatherOverlay.SetActive(GetTree(), marked);
    }

    private float TargetGroundWetness()
    {
      return DebugOverrideEnabled ? DebugGroundWetness : _groundWetness;
    }

    private (float Line, float Full) TargetSnowLine()
    {
      if (DebugOverrideEnabled)
      {
        return (DebugSnowLine, Mathf.Max(DebugSnowFull, DebugSnowLine + 1.0f));
      }

      return (_snowLineTarget, _snowFullTarget);
    }

    /// <summary>Eases a line the server moved, but lets snow appear or vanish at once, not slide down.</summary>
    private float ApproachSnowLine(float value, float target, float delta)
    {
      if (value >= NoSnowLine || target >= NoSnowLine)
      {
        return target;
      }

      return Approach(value, target, delta, SnowLineSeconds, SnowLineSeconds);
    }

    private int TargetManaTier()
    {
      return DebugOverrideEnabled ? DebugManaTier : _manaTier;
    }

    private int TargetDoomLevel()
    {
      return DebugOverrideEnabled ? DebugDoomLevel : _doomLevel;
    }

    private float TargetTemperature()
    {
      return DebugOverrideEnabled ? DebugTemperatureCelsius : _temperatureTarget;
    }

    private Vector3 TargetWind(WeatherLook look)
    {
      var speed = DebugOverrideEnabled ? DebugWindSpeed : _windSpeed;
      var direction = DebugOverrideEnabled ? Mathf.DegToRad(DebugWindDirectionDegrees) : _windDirection;

      return new Vector3(Mathf.Cos(direction), 0.0f, Mathf.Sin(direction)) * speed * look.WindScale;
    }

    private Vector3 Gusted(Vector3 wind, double delta)
    {
      _gustClock += delta;
      var swell = _gustNoise.GetNoise1D((float)_gustClock);

      // A gust lifts the wind further than a lull drops it, which is what reads as a storm rather than a pulse.
      var lift = swell > 0.0f ? swell * 2.0f : swell * 0.6f;

      return wind * Mathf.Max(1.0f + _gustiness * lift, 0.0f);
    }

    /// <summary>
    /// Exponential approach with a different time constant in each direction.
    /// </summary>
    /// <remarks>
    /// Framerate independent, which a plain lerp by <c>delta</c> is not - and it matters here because the slow
    /// direction is measured in minutes, where the error would compound into a visibly different world on a
    /// fast machine than on a slow one.
    /// </remarks>
    private static float Approach(float value, float target, float delta, float riseSeconds, float fallSeconds)
    {
      var seconds = Mathf.Max(target > value ? riseSeconds : fallSeconds, 0.001f);

      return Mathf.Lerp(value, target, 1.0f - Mathf.Exp(-delta / seconds));
    }

    private void Publish()
    {
      RenderingServer.GlobalShaderParameterSet(WetnessParameter, _wetness);
      RenderingServer.GlobalShaderParameterSet(Snow, _snow);
      RenderingServer.GlobalShaderParameterSet(Temperature, _temperature);
      RenderingServer.GlobalShaderParameterSet(SnowLineParameter, _snowLine);
      RenderingServer.GlobalShaderParameterSet(SnowFullParameter, _snowFull);
      RenderingServer.GlobalShaderParameterSet(RainParameter, _rainRate);
      RenderingServer.GlobalShaderParameterSet(OvercastParameter, _overcast);
      RenderingServer.GlobalShaderParameterSet(WindParameter, _gustedWind);

      _publishedRainRate = _rainRate;
      _publishedOvercast = _overcast;
      _publishedWind = _gustedWind;
    }
  }
}
