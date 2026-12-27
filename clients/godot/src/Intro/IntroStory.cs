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

    /// <summary>An effect that lands on a tile, as a bolt of lightning.</summary>
    void CueAt(string name, (int X, int Y) tile);

    /// <summary>The Fire Ball skill comes down on a tile, cast by nobody.</summary>
    void DropFireball((int X, int Y) tile);

    /// <summary>Sets the ground alight within <paramref name="radius"/> tiles of <paramref name="tile"/>.</summary>
    void Ignite((int X, int Y) tile, int radius);

    /// <summary>The doom grows: the sky darkens further over the arena.</summary>
    void DeepenTheDoom();

    /// <summary>The master is held where they stand under the immobilized debuff: while the screen is still black, until
    /// the fight begins, and for good once it is lost.</summary>
    void RootMaster();

    void FreeMaster();

    void OpenRifts();

    void SummonHerald();

    /// <summary>Rift crawlers pour out of the small rifts and the Herald turns on the master, who may move again.</summary>
    void BeginFight();

    /// <summary>
    /// The Herald walks up to the beaten master, and <see cref="IntroStory.OnHeraldBeforeTheMaster"/> says he is there.
    /// </summary>
    void BringTheHerald();

    /// <summary>The Herald's blade takes the last of the master's health.</summary>
    void StabTheMaster();

    /// <summary>
    /// The master's body falls dead, as a body does in the game, and lies alone: the Herald, the rifts, the sigil and the
    /// storm are gone.
    /// </summary>
    void LayTheMasterDown();

    /// <summary>The master stands up again, full of the blade's mana, before the Herald and the great rift.</summary>
    void RaiseTheMaster();

    /// <summary>The Herald goes for the risen master.</summary>
    void SendTheHerald();

    /// <summary>The Herald stops where he is.</summary>
    void HoldTheHerald();

    /// <summary>The master's mana leaves them all at once and throws the Herald back into the rift.</summary>
    void ThrowTheHerald();
  }

  /// <summary>
  /// The intro's story: which way is open, and what happens when. Driven by what the local zone sees the player do.
  /// </summary>
  public sealed class IntroStory
  {
    public static class Cues
    {
      public const string Opening = "opening";
      public const string WakeUp = "wake_up";
      public const string WayWest = "way_west";
      public const string Quake = "quake";
      public const string Scream = "scream";
      public const string Lightning = "lightning";
      public const string RiftOpens = "rift_opens";
      public const string FightBegins = "fight_begins";
      public const string MasterBeaten = "master_beaten";
      public const string BladeForms = "blade_forms";
      public const string Stab = "stab";
      public const string MasterRises = "master_rises";
      public const string ManaHolds = "mana_holds";
      public const string EruptionReady = "eruption_ready";
      public const string Eruption = "eruption";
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

    /// <summary>Long enough for the screen to start clearing.</summary>
    public const double WakeUpThoughtDelaySeconds = 2.5;

    private const double HouseDoorThoughtDelaySeconds = 0.6;
    private const double ForestThoughtDelaySeconds = 0.6;

    /// <summary>The scream comes from far away, a moment after the ground shakes; the player's alarm after it.</summary>
    private const double ScreamDelaySeconds = 1.2;
    private const double AlarmThoughtDelaySeconds = 2.0;
    private const double AfterHerThoughtDelaySeconds = 1.0;

    /// <summary>The storm in the north: something strikes this often, near the master but never on them.</summary>
    private const double MinStrikeGapSeconds = 1.2;
    private const double MaxStrikeGapSeconds = 2.4;
    private const int StrikeMinTiles = 5;
    private const int StrikeMaxTiles = 13;

    /// <summary>
    /// How long a Fire Ball falls before it lands and the grass catches: the height and speed of the flight in the
    /// client's <c>fire_ball.tres</c>.
    /// </summary>
    public const double FireballFallSeconds = 12.0 / 20.0;

    /// <summary>The master takes in what came down.</summary>
    private const double RainingFireThoughtDelaySeconds = 0.8;

    /// <summary>The master stops on reaching the summoning ring.</summary>
    public const double CircleStopRadius = IntroLayout.SummoningRingRadius + 1.0;

    public const double RiftToHeraldSeconds = 2.0;
    public const double HeraldToSpeechSeconds = 2.5;

    /// <summary>The beaten master and the player both take in that it is over before the Herald moves.</summary>
    public const double BeatenToHeraldSeconds = 1.2;

    /// <summary>The blade has taken shape before he speaks (<c>mana_blade.gd</c>).</summary>
    public const double BladeToSpeechSeconds = 1.6;

    /// <summary>
    /// The intro scene is black this long after the stab (<c>rebirth_sequence.gd</c>, <c>_THRUST_SEC</c>); the body falls and
    /// the field is cleared behind the black.
    /// </summary>
    public const double StabToBodySeconds = 0.6;

    public const double RiseToSpeechSeconds = 3.5;

    /// <summary>How long the Herald goes for the risen master before their mana catches him, short of them.</summary>
    public const double RushSeconds = 0.8;
    public const double HeldToEruptionSeconds = 1.8;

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

    public bool MasterIsBeaten { get; private set; }

    public bool MasterHasFallen { get; private set; }

    public bool MasterHasRisen { get; private set; }

    /// <summary>Mana Eruption is on the master's bar, and using it ends the intro.</summary>
    public bool EruptionIsReady { get; private set; }

    public bool HasErupted { get; private set; }

    private bool _hasWokenUp;
    private bool _onTheWayWest;
    private bool _noteRead;
    private bool _inTheStorm;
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

    /// <summary>The screen is black and the opening is spoken, which is the intro scene's to play.</summary>
    public void OnMasterArrived()
    {
      _stage.RootMaster();
      _stage.Cue(Cues.Opening);
    }

    /// <summary>The intro scene has played the opening, however long its recording is.</summary>
    public void OnOpeningPlayed()
    {
      if (_hasWokenUp)
      {
        return;
      }

      _hasWokenUp = true;
      _stage.FreeMaster();
      _stage.Cue(Cues.WakeUp);
      After(WakeUpThoughtDelaySeconds, () =>
      {
        _stage.Think("INTRO_THOUGHT_WAKE");
        _stage.Think("INTRO_THOUGHT_GET_DRESSED");
      });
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

    /// <summary>Where the master stands now; the way west, the storm in the north and the stop at the circle go by it.</summary>
    public void OnMasterMoved((long X, long Y) tile)
    {
      _masterTile = tile;
      if (!_onTheWayWest && tile.X < HomeExit.Tiles.Left)
      {
        _onTheWayWest = true;
        _stage.Cue(Cues.WayWest);
      }

      if (!_noteRead)
      {
        return;
      }

      if (!_inTheStorm && IsUnderTheStorm(tile.X, tile.Y))
      {
        _inTheStorm = true;
        _untilStrike = MinStrikeGapSeconds;
      }

      if (!_inTheArena && L.Arena.Contains(tile.X, tile.Y))
      {
        _inTheArena = true;
        _stage.DeepenTheDoom();
      }

      if (_inTheArena && !_atTheCircle && L.DistanceToCircleCentre(tile.X, tile.Y) <= CircleStopRadius)
      {
        ReachTheCircle();
      }
    }

    /// <summary>The arena and the path to it, from where the way north was closed.</summary>
    private static bool IsUnderTheStorm(long x, long y) =>
      L.Arena.Contains(x, y) || L.NorthPath.Contains(x, y) && y < ArenaPath.Tiles.Top;

    /// <summary>Fireballs and lightning fall around the master on the way to the circle, and the grass burns.</summary>
    private void StrikeWhenDue(double deltaSeconds)
    {
      if (!_inTheStorm || _heraldHasCome)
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
        _stage.DropFireball(tile);
        After(FireballFallSeconds, () => _stage.Ignite(tile, 1));
      }
      else
      {
        _stage.CueAt(Cues.Lightning, tile);
        _stage.Ignite(tile, 0);
      }

      if (_strikes == 1)
      {
        After(FireballFallSeconds + RainingFireThoughtDelaySeconds, () => _stage.Think("INTRO_THOUGHT_RAINING_FIRE"));
      }
    }

    /// <summary>Open ground under the storm a few tiles from the master, or null if a few tries find none.</summary>
    private (int X, int Y)? StrikeTarget()
    {
      for (var attempt = 0; attempt < 12; attempt++)
      {
        var angle = _random.NextDouble() * 2 * Math.PI;
        var distance = StrikeMinTiles + _random.NextDouble() * (StrikeMaxTiles - StrikeMinTiles);
        var x = (int)Math.Round(_masterTile.X + Math.Cos(angle) * distance);
        var y = (int)Math.Round(_masterTile.Y + Math.Sin(angle) * distance);
        if (IsUnderTheStorm(x, y) && L.IsOpen(x, y))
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
      else if (topicId == IntroHerald.GroanTopic && MasterIsBeaten && !MasterHasFallen)
      {
        Stab();
      }
      else if (topicId == IntroHerald.ItIsMineTopic && MasterHasRisen && !EruptionIsReady && !HasErupted)
      {
        CatchTheHerald();
      }

      var next = IntroHerald.After(topicId);
      if (next != null)
      {
        Herald(next);
      }
    }

    /// <summary>The master cannot win. They are frozen where they stand, and the Herald comes to end it himself.</summary>
    public void OnMasterBeaten()
    {
      MasterIsBeaten = true;
      _stage.RootMaster();
      _stage.Cue(Cues.MasterBeaten);
      After(BeatenToHeraldSeconds, _stage.BringTheHerald);
    }

    public void OnHeraldBeforeTheMaster()
    {
      _stage.Cue(Cues.BladeForms);
      After(BladeToSpeechSeconds, () => Herald(IntroHerald.LastWords));
    }

    /// <summary>The blade goes in. What the master thinks as they lie there is the intro scene's to play.</summary>
    private void Stab()
    {
      MasterHasFallen = true;
      _stage.StabTheMaster();
      _stage.Cue(Cues.Stab);
      After(StabToBodySeconds, _stage.LayTheMasterDown);
    }

    /// <summary>The intro scene has played the master's last thoughts, and the blade is all in them.</summary>
    public void OnBladeAbsorbed()
    {
      if (!MasterHasFallen || MasterHasRisen)
      {
        return;
      }

      MasterHasRisen = true;
      _stage.RaiseTheMaster();
      _stage.Cue(Cues.MasterRises);
      After(RiseToSpeechSeconds, () => Herald(IntroHerald.Surprise));
    }

    private void CatchTheHerald()
    {
      _stage.SendTheHerald();
      After(RushSeconds, () =>
      {
        _stage.HoldTheHerald();
        _stage.Cue(Cues.ManaHolds);
      });
      After(RushSeconds + HeldToEruptionSeconds, () =>
      {
        EruptionIsReady = true;
        _stage.Cue(Cues.EruptionReady);
      });
    }

    /// <summary>The bar holds one skill, so any skill used is Mana Eruption. It ends the intro.</summary>
    public void OnSkillUsed()
    {
      if (!EruptionIsReady)
      {
        return;
      }

      EruptionIsReady = false;
      HasErupted = true;
      _stage.ThrowTheHerald();
      _stage.Cue(Cues.Eruption);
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
