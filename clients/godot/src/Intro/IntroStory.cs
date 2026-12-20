using System;
using System.Collections.Generic;
using L = BestiaBehemothClient.Intro.IntroLayout;

namespace BestiaBehemothClient.Intro
{
  /// <summary>A line of tiles the story keeps the master from crossing until it is ready, and what they think then.</summary>
  public sealed record IntroGate(string Name, TileRect Tiles, string ThoughtKey);

  /// <summary>An effect with no server message, for the intro scene to play; some land on a tile.</summary>
  public sealed record IntroCue(string Name, (int X, int Y)? Tile = null);

  /// <summary>What the story can make happen; the local zone puts it on the wire or hands it to the intro scene.</summary>
  public interface IIntroStage
  {
    /// <summary>The master thinks a line: a conversation window with no answers.</summary>
    void Think(string textKey);

    /// <summary>Someone speaks to the master in the conversation window, with the answers the master may give.</summary>
    void Say(ulong speakerId, string speakerName, IntroTalk talk);

    /// <summary>An effect with no server message, played by the intro scene's <c>intro_stage.gd</c>.</summary>
    void Cue(string name);

    void OpenHouseDoor();

    /// <summary>The wall across a story gate comes down.</summary>
    void OpenGate(IntroGate gate);

    /// <summary>The sky turns to the doom of a tearing world, under a thunderstorm.</summary>
    void BreakTheSky();

    /// <summary>Dörthe is gone, and her note lies where she stood.</summary>
    void TakeDoertheAway();

    void ShowNote();

    /// <summary>An effect that lands on a tile: a bolt of lightning, or a fireball.</summary>
    void CueAt(string name, (int X, int Y) tile);

    /// <summary>Sets the ground alight within <paramref name="radius"/> tiles of <paramref name="tile"/>.</summary>
    void Ignite((int X, int Y) tile, int radius);

    /// <summary>The doom grows: the sky darkens further over the arena.</summary>
    void DeepenTheDoom();

    /// <summary>The master stops and stays where they stand.</summary>
    void HoldMaster();

    /// <summary>The master is held where they stand under the immobilized debuff, until the fight begins.</summary>
    void RootMaster();

    void OpenRifts();

    void SummonHerald();

    /// <summary>Rift crawlers pour out of the small rifts and the Herald turns on the master, who may move again.</summary>
    void BeginFight();

    /// <summary>The master's body falls dead, as a body does in the game.</summary>
    void StrikeTheMasterDead();

    /// <summary>
    /// Everything but the master leaves the arena: the creatures, the Herald and the rifts. A body that fell off the
    /// stone circle is laid on it.
    /// </summary>
    void ClearTheField();
  }

  /// <summary>
  /// The intro's story: which way is open, and what happens when. Driven by what the local zone sees the player do.
  /// </summary>
  public sealed class IntroStory
  {
    public static class Cues
    {
      public const string WakeUp = "wake_up";
      public const string Quake = "quake";
      public const string Scream = "scream";
      public const string Lightning = "lightning";
      public const string Fireball = "fireball";
      public const string RiftOpens = "rift_opens";
      public const string FightBegins = "fight_begins";
      public const string MasterFalls = "master_falls";
    }

    /// <summary>Across the path west, a few tiles out of the home.</summary>
    public static readonly IntroGate HomeExit = new("home_exit",
      new TileRect(L.Home.Left - 3, L.WestPath.Top - 4, L.Home.Left - 3, L.WestPath.Bottom + 4),
      "INTRO_THOUGHT_DOERTHE_FIRST");

    /// <summary>Across the path north, a few tiles above the junction.</summary>
    public static readonly IntroGate ArenaPath = new("arena_path",
      new TileRect(L.NorthPath.Left - 4, L.WestPath.Top - 5, L.NorthPath.Right + 4, L.WestPath.Top - 5),
      "INTRO_THOUGHT_FIREWOOD_FIRST");

    /// <summary>Every gate, closed until the story opens it.</summary>
    public static readonly IntroGate[] Gates = { HomeExit, ArenaPath };

    /// <summary>Long enough for the loading screen to go and the screen to start clearing.</summary>
    public const double WakeUpThoughtDelaySeconds = 2.5;

    private const double HouseDoorThoughtDelaySeconds = 0.6;
    private const double ForestThoughtDelaySeconds = 0.6;

    /// <summary>The scream comes from far away, a moment after the ground shakes; the player's alarm after it.</summary>
    private const double ScreamDelaySeconds = 1.2;
    private const double AlarmThoughtDelaySeconds = 2.0;
    private const double AfterHerThoughtDelaySeconds = 1.0;

    /// <summary>The arena's storm: something strikes this often, near the master but never on them.</summary>
    private const double MinStrikeGapSeconds = 1.2;
    private const double MaxStrikeGapSeconds = 2.4;
    private const int StrikeMinTiles = 5;
    private const int StrikeMaxTiles = 13;

    /// <summary>How long a fireball falls before it lands and the grass catches.</summary>
    public const double FireballFallSeconds = 0.9;

    /// <summary>The master stops on reaching the summoning ring.</summary>
    public const double CircleStopRadius = IntroLayout.SummoningRingRadius + 1.0;

    public const double RiftToHeraldSeconds = 2.0;
    public const double HeraldToSpeechSeconds = 1.5;

    /// <summary>
    /// The intro scene is black this long after the master falls (<c>intro_stage.gd</c>, <c>_FALL_TO_BLACK_SEC</c>); the
    /// field is cleared behind the black, so the body lies alone when the view returns.
    /// </summary>
    public const double FieldClearsAfterSeconds = 0.6;

    /// <summary>One thought per gate in this time, however often the player clicks into it.</summary>
    private const double GateThoughtPauseSeconds = 6.0;

    private readonly IIntroStage _stage;
    private readonly HashSet<IntroGate> _closed = new(Gates);
    private readonly List<(double Due, Action Act)> _scheduled = new();
    private readonly Dictionary<IntroGate, double> _lastThoughtAt = new();

    private double _now;

    private bool _chestEmptied;
    private bool _appleEaten;
    private bool _houseDoorOpen;
    private bool _askedForWood;
    private double _lastHatchetThoughtAt = double.NegativeInfinity;

    /// <summary>Logs the master has to carry before the world breaks.</summary>
    public const uint FirewoodLogs = 2;

    public bool FirewoodGathered { get; private set; }

    public bool WorldIsBreaking { get; private set; }

    public bool FightHasBegun { get; private set; }

    public bool MasterHasFallen { get; private set; }

    private bool _noteRead;
    private bool _inTheArena;
    private bool _atTheCircle;
    private bool _heraldHasCome;
    private double _untilStrike;
    private int _strikes;
    private (long X, long Y) _masterTile;
    private readonly Random _random = new(13);

    public IntroStory(IIntroStage stage)
    {
      _stage = stage;
    }

    public void Tick(double deltaSeconds)
    {
      _now += deltaSeconds;
      StrikeWhenDue(deltaSeconds);

      var due = _scheduled.FindAll(s => s.Due <= _now);
      _scheduled.RemoveAll(s => s.Due <= _now);
      foreach (var (_, act) in due)
      {
        act();
      }
    }

    public void OnMasterArrived()
    {
      _stage.Cue(Cues.WakeUp);
      After(WakeUpThoughtDelaySeconds, () => _stage.Think("INTRO_THOUGHT_WAKE"));
    }

    /// <summary>The gate that keeps the master off this tile, or null if the story lets them step there.</summary>
    public IntroGate ClosedGateAt(long x, long y)
    {
      foreach (var gate in _closed)
      {
        if (gate.Tiles.Contains(x, y))
        {
          return gate;
        }
      }

      return null;
    }

    public void OnGateRefused(IntroGate gate)
    {
      if (_lastThoughtAt.TryGetValue(gate, out var last) && _now - last < GateThoughtPauseSeconds)
      {
        return;
      }

      _lastThoughtAt[gate] = _now;
      // With the firewood in the bag, the way north waits for Dörthe's note rather than for the wood.
      _stage.Think(gate == ArenaPath && WorldIsBreaking ? "INTRO_THOUGHT_FIND_DOERTHE_FIRST" : gate.ThoughtKey);
    }

    public void Open(IntroGate gate)
    {
      _closed.Remove(gate);
      _stage.OpenGate(gate);
    }

    public void OnChestEmptied()
    {
      _chestEmptied = true;
      OpenTheHouseWhenReady();
    }

    public void OnAppleEaten()
    {
      _appleEaten = true;
      OpenTheHouseWhenReady();
    }

    /// <summary>With the chest emptied and the apple eaten, the door opens, and the player thinks where to look first.</summary>
    private void OpenTheHouseWhenReady()
    {
      if (_houseDoorOpen || !_chestEmptied || !_appleEaten)
      {
        return;
      }

      _houseDoorOpen = true;
      _stage.OpenHouseDoor();
      After(HouseDoorThoughtDelaySeconds, () => _stage.Think("INTRO_THOUGHT_FIND_HER"));
    }

    public void OnTalkTo(ulong entityId)
    {
      if (entityId == IntroDoerthe.EntityId && !WorldIsBreaking)
      {
        Doerthe(_askedForWood ? IntroDoerthe.Reminder : IntroDoerthe.Greeting);
      }
    }

    public void OnAnswer(ulong entityId, int topicId)
    {
      if (entityId == IntroHerald.EntityId)
      {
        OnAnswerToHerald(topicId);
        return;
      }

      if (entityId != IntroDoerthe.EntityId)
      {
        return;
      }

      if (topicId == IntroDoerthe.WoodTopic && !_askedForWood)
      {
        _askedForWood = true;
        Open(HomeExit);
        After(ForestThoughtDelaySeconds, () => _stage.Think("INTRO_THOUGHT_FOREST"));
      }

      var next = IntroDoerthe.After(topicId);
      if (next != null)
      {
        Doerthe(next);
      }
    }

    public void OnChopWithoutHatchet()
    {
      if (_now - _lastHatchetThoughtAt < GateThoughtPauseSeconds)
      {
        return;
      }

      _lastHatchetThoughtAt = _now;
      _stage.Think("INTRO_THOUGHT_HATCHET_FIRST");
    }

    public void OnLogPickedUp(uint logsCarried)
    {
      if (logsCarried < FirewoodLogs || FirewoodGathered)
      {
        return;
      }

      FirewoodGathered = true;
      BreakTheWorld();
    }

    /// <summary>
    /// The firewood is gathered and the world tears: the sky turns, the ground quakes, a scream rings from far away,
    /// and Dörthe is gone.
    /// </summary>
    private void BreakTheWorld()
    {
      WorldIsBreaking = true;
      _stage.BreakTheSky();
      _stage.Cue(Cues.Quake);
      _stage.TakeDoertheAway();
      After(ScreamDelaySeconds, () => _stage.Cue(Cues.Scream));
      After(AlarmThoughtDelaySeconds, () => _stage.Think("INTRO_THOUGHT_WHATS_HAPPENING"));
    }

    /// <summary>Her note says she went to the market, which lies north: the way north opens the first time it is read.</summary>
    public void OnNoteRead()
    {
      _stage.ShowNote();
      if (_noteRead)
      {
        return;
      }

      _noteRead = true;
      Open(ArenaPath);
      After(AfterHerThoughtDelaySeconds, () => _stage.Think("INTRO_THOUGHT_AFTER_HER"));
    }

    /// <summary>Where the master stands now; the arena's storm and the stop at the circle go by it.</summary>
    public void OnMasterMoved((long X, long Y) tile)
    {
      _masterTile = tile;
      if (!_noteRead)
      {
        return;
      }

      if (!_inTheArena && L.Arena.Contains(tile.X, tile.Y))
      {
        _inTheArena = true;
        _untilStrike = MinStrikeGapSeconds;
        _stage.DeepenTheDoom();
      }

      if (_inTheArena && !_atTheCircle && L.DistanceToCircleCentre(tile.X, tile.Y) <= CircleStopRadius)
      {
        ReachTheCircle();
      }
    }

    /// <summary>Lightning and fireballs fall around the master on the way to the circle, and the grass burns.</summary>
    private void StrikeWhenDue(double deltaSeconds)
    {
      if (!_inTheArena || _heraldHasCome)
      {
        return;
      }

      _untilStrike -= deltaSeconds;
      if (_untilStrike > 0)
      {
        return;
      }

      _untilStrike = MinStrikeGapSeconds + _random.NextDouble() * (MaxStrikeGapSeconds - MinStrikeGapSeconds);
      var target = StrikeTarget();
      if (target == null)
      {
        return;
      }

      var tile = target.Value;
      if (_strikes++ % 2 == 0)
      {
        _stage.CueAt(Cues.Lightning, tile);
        _stage.Ignite(tile, 0);
      }
      else
      {
        _stage.CueAt(Cues.Fireball, tile);
        After(FireballFallSeconds, () => _stage.Ignite(tile, 1));
      }
    }

    /// <summary>Open arena ground a few tiles from the master, or null if a few tries find none.</summary>
    private (int X, int Y)? StrikeTarget()
    {
      for (var attempt = 0; attempt < 12; attempt++)
      {
        var angle = _random.NextDouble() * 2 * Math.PI;
        var distance = StrikeMinTiles + _random.NextDouble() * (StrikeMaxTiles - StrikeMinTiles);
        var x = (int)Math.Round(_masterTile.X + Math.Cos(angle) * distance);
        var y = (int)Math.Round(_masterTile.Y + Math.Sin(angle) * distance);
        if (L.Arena.Contains(x, y) && L.IsOpen(x, y))
        {
          return (x, y);
        }
      }

      return null;
    }

    /// <summary>At the summoning ring the master stops, the rifts tear open, and the Herald steps out to speak.</summary>
    private void ReachTheCircle()
    {
      _atTheCircle = true;
      _stage.RootMaster();
      _stage.Cue(Cues.Quake);
      _stage.Cue(Cues.RiftOpens);
      _stage.OpenRifts();
      After(RiftToHeraldSeconds, () =>
      {
        _heraldHasCome = true;
        _stage.SummonHerald();
      });
      After(RiftToHeraldSeconds + HeraldToSpeechSeconds, () => Herald(IntroHerald.Greeting));
    }

    private void OnAnswerToHerald(int topicId)
    {
      if (topicId == IntroHerald.WhereIsDoertheTopic && !FightHasBegun)
      {
        FightHasBegun = true;
        _stage.Cue(Cues.FightBegins);
        _stage.BeginFight();
      }

      var next = IntroHerald.After(topicId);
      if (next != null)
      {
        Herald(next);
      }
    }

    /// <summary>The master cannot win: when they fall, they are held where they lie, and what comes after begins.</summary>
    public void OnMasterFell()
    {
      MasterHasFallen = true;
      _stage.HoldMaster();
      _stage.StrikeTheMasterDead();
      _stage.Cue(Cues.MasterFalls);
      After(FieldClearsAfterSeconds, _stage.ClearTheField);
    }

    private void Herald(IntroTalk talk)
    {
      _stage.Say(IntroHerald.EntityId, IntroHerald.Name, talk);
      if (talk.Voice != null)
      {
        _stage.Cue(talk.Voice);
      }
    }

    private void Doerthe(IntroTalk talk) => _stage.Say(IntroDoerthe.EntityId, IntroDoerthe.Name, talk);

    private void After(double seconds, Action act) => _scheduled.Add((_now + seconds, act));
  }
}
