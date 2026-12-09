using System;
using System.Collections.Generic;
using L = BestiaBehemothClient.Intro.IntroLayout;

namespace BestiaBehemothClient.Intro
{
  /// <summary>A line of tiles the story keeps the master from crossing until it is ready, and what they think then.</summary>
  public sealed record IntroGate(string Name, TileRect Tiles, string ThoughtKey);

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
  }

  /// <summary>
  /// The intro's story: which way is open, and what happens when. Driven by what the local zone sees the player do.
  /// </summary>
  public sealed class IntroStory
  {
    public static class Cues
    {
      public const string WakeUp = "wake_up";
    }

    /// <summary>Across the path west, a few tiles out of the home.</summary>
    public static readonly IntroGate HomeExit = new("home_exit",
      new TileRect(L.Home.Left - 3, L.WestPath.Top - 4, L.Home.Left - 3, L.WestPath.Bottom + 4),
      "INTRO_THOUGHT_DOERTHE_FIRST");

    /// <summary>Across the path north, a few tiles above the junction.</summary>
    public static readonly IntroGate ArenaPath = new("arena_path",
      new TileRect(L.NorthPath.Left - 4, L.WestPath.Top - 5, L.NorthPath.Right + 4, L.WestPath.Top - 5),
      "INTRO_THOUGHT_FIREWOOD_FIRST");

    /// <summary>Long enough for the loading screen to go and the screen to start clearing.</summary>
    public const double WakeUpThoughtDelaySeconds = 2.5;

    private const double HouseDoorThoughtDelaySeconds = 0.6;
    private const double ForestThoughtDelaySeconds = 0.6;

    /// <summary>One thought per gate in this time, however often the player clicks into it.</summary>
    private const double GateThoughtPauseSeconds = 6.0;

    private readonly IIntroStage _stage;
    private readonly HashSet<IntroGate> _closed = new() { HomeExit, ArenaPath };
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

    public IntroStory(IIntroStage stage)
    {
      _stage = stage;
    }

    public void Tick(double deltaSeconds)
    {
      _now += deltaSeconds;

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
      _stage.Think(gate.ThoughtKey);
    }

    public void Open(IntroGate gate) => _closed.Remove(gate);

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
      if (entityId == IntroDoerthe.EntityId)
      {
        Doerthe(_askedForWood ? IntroDoerthe.Reminder : IntroDoerthe.Greeting);
      }
    }

    public void OnAnswer(ulong entityId, int topicId)
    {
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
      if (logsCarried >= FirewoodLogs)
      {
        FirewoodGathered = true;
      }
    }

    private void Doerthe(IntroTalk talk) => _stage.Say(IntroDoerthe.EntityId, IntroDoerthe.Name, talk);

    private void After(double seconds, Action act) => _scheduled.Add((_now + seconds, act));
  }
}
