using System;
using System.Collections.Generic;
using BestiaBehemothClient.Bnet.Message;
using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// Walks the intro's master the way zone-server walks a player, so the client's own prediction is confirmed
  /// instead of snapped back.
  /// </summary>
  /// <remarks>
  /// The rules are the server's: <c>ClientLeg.adopt</c> takes the client's predicted steps as far as each one is
  /// walkable, <c>MoveSystem</c> advances along them by ground distance, and <c>Path</c> decides what goes on the
  /// wire - the path once when set, an empty path at the stop, and a position every
  /// <see cref="PositionResyncSteps"/> steps.
  /// </remarks>
  public sealed class LocalMover
  {
    public const int PositionResyncSteps = 8;

    private readonly IntroMap _map;
    private readonly Func<long, long, IntroGate> _closedGateAt;
    private readonly float _speed;

    private readonly List<Vec3> _path = new();
    private bool _walking;
    private bool _restartsStep;
    private float _stepProgress;
    private int _stepsSinceSync;

    private bool _pathChanged;
    private bool _stopped;
    private bool _positionChanged;

    public Vec3 Position { get; private set; }

    /// <summary>The story gate the last move was cut at, or null if none stood in its way.</summary>
    public IntroGate RefusedAtGate { get; private set; }

    /// <param name="closedGateAt">The story's gate on a tile, which stops a walk like a cliff does.</param>
    public LocalMover(IntroMap map, Vec3 start, float speed, Func<long, long, IntroGate> closedGateAt = null)
    {
      _map = map;
      _speed = speed;
      _closedGateAt = closedGateAt ?? ((_, _) => null);
      Position = start;
    }

    public void Move(MoveEntity move)
    {
      RefusedAtGate = null;
      if (move.Waypoints.Count == 0)
      {
        Stop();
        return;
      }

      Adopt(DeltaPathConvert.Decode(move.FirstLeg));
      ExtendTowards(move.Waypoints[move.Waypoints.Count - 1]);
      _click = move.Click;
      _pathChanged = true;
    }

    /// <summary>
    /// Turns the walk towards <paramref name="target"/> from where it is, as a creature chasing someone does: the step
    /// under way is kept when the new way starts with it, so a chase that only bends does not hitch.
    /// </summary>
    public void Head(Vec3 target)
    {
      var steps = WayTo(Position, target);
      if (steps.Count == 0)
      {
        return;
      }

      if (_walking && SameColumn(_path[0], steps[0]))
      {
        _path.Clear();
        _path.AddRange(steps);
        _pathChanged = true;
        return;
      }

      StartWalk(steps);
    }

    /// <summary>The newest click the walk answers, as the real zone's Path carries it.</summary>
    private uint _click;

    public bool IsWalking => _walking;

    /// <summary>Advances the walk by one server tick and returns what the server would sync at its end.</summary>
    public List<ComponentDelta> Tick(float tickSeconds)
    {
      if (_walking)
      {
        Advance(tickSeconds);
      }

      var changes = new List<ComponentDelta>();
      if (_stopped)
      {
        changes.Add(new ComponentDelta { Path = new PathComponentSMSG { StopPosition = Position.Clone(), Click = _click } });
      }
      else if (_pathChanged && _walking)
      {
        changes.Add(new ComponentDelta
        {
          Path = new PathComponentSMSG
          {
            Path = DeltaPathConvert.Encode(_path), StartOffset = StartOffset(), Click = _click
          }
        });
      }

      if (_positionChanged)
      {
        changes.Add(new ComponentDelta { Position = new PositionComponent { Position = Position.Clone() } });
      }

      _stopped = false;
      _pathChanged = false;
      _positionChanged = false;
      return changes;
    }

    /// <summary>Puts the mover down on <paramref name="tile"/> without a walk, as a teleport does.</summary>
    public void Place(Vec3 tile)
    {
      Stop();
      Position = tile;
    }

    /// <summary>Ends the walk where the master stands, as an empty move does.</summary>
    public void Stop()
    {
      if (!_walking)
      {
        return;
      }

      _path.Clear();
      _walking = false;
      _stepProgress = 0f;
      _stopped = true;
    }

    private void Adopt(List<Vec3> requested)
    {
      if (requested.Count == 0)
      {
        return;
      }

      // A route picked mid-walk joins the walk under way at the tile it starts on.
      var joinAt = _walking ? _path.FindIndex(tile => SameColumn(tile, requested[0])) : -1;
      if (joinAt >= 0)
      {
        var rerouted = WalkableSteps(_path[joinAt], requested.GetRange(1, requested.Count - 1));
        _path.RemoveRange(joinAt + 1, _path.Count - joinAt - 1);
        _path.AddRange(rerouted);
        _pathChanged = true;
        return;
      }

      // A click drawn from the tile the walk is about to end on joins on after it.
      if (_walking && IsAdjacent(_path[^1], requested[0]))
      {
        var appended = WalkableSteps(_path[^1], requested);
        if (appended.Count > 0)
        {
          _path.AddRange(appended);
          _pathChanged = true;
          return;
        }
      }

      var steps = WalkableSteps(Position, requested);
      if (steps.Count == 0)
      {
        // The client drew its click from a tile this does not agree it stands on, so tell it where it is.
        _positionChanged = true;
        return;
      }

      StartWalk(steps);
    }

    /// <summary>
    /// The server plans a journey past the client's steps: a straight line where that gets there, and otherwise a
    /// way around the cliffs and walls, as its pathfinder finds one. A target nothing leads to is walked towards as
    /// far as the straight line goes, which is also how a closed story gate stops a walk.
    /// </summary>
    private void ExtendTowards(Vec3 target)
    {
      var from = _walking ? _path[^1] : Position;
      var steps = WayTo(from, target);
      if (steps.Count == 0)
      {
        return;
      }

      if (_walking)
      {
        _path.AddRange(steps);
        _pathChanged = true;
      }
      else
      {
        StartWalk(steps);
      }
    }

    private List<Vec3> WayTo(Vec3 from, Vec3 target)
    {
      var line = new List<Vec3>();
      var (x, y) = (from.X, from.Y);

      while (x != target.X || y != target.Y)
      {
        x += Math.Sign(target.X - x);
        y += Math.Sign(target.Y - y);
        line.Add(new Vec3 { X = x, Y = y, Z = from.Z });
      }

      var steps = WalkableSteps(from, line);
      if (line.Count > 0 && steps.Count < line.Count)
      {
        var around = IntroPathfinder.Find(from, target, (a, b) => CanStep(a, b, out var landing) ? landing : null);
        if (around != null)
        {
          steps = around;
          RefusedAtGate = null;
        }
      }

      return steps;
    }

    private void StartWalk(List<Vec3> steps)
    {
      _path.Clear();
      _path.AddRange(steps);
      _walking = true;
      _restartsStep = true;
      _pathChanged = true;
    }

    private void Advance(float tickSeconds)
    {
      if (_restartsStep)
      {
        _restartsStep = false;
        _stepProgress = 0f;
        _stepsSinceSync = 0;
      }

      _stepProgress += _speed * tickSeconds;

      var stepped = 0;
      while (_path.Count > 0)
      {
        var stepLength = GroundDistance(Position, _path[0]);
        if (_stepProgress < stepLength)
        {
          break;
        }

        _stepProgress -= stepLength;
        Position = _path[0];
        _path.RemoveAt(0);
        stepped++;
      }

      if (_path.Count == 0)
      {
        _walking = false;
        _stepProgress = 0f;
        _stopped = true;
        return;
      }

      _stepsSinceSync += stepped;
      if (_stepsSinceSync >= PositionResyncSteps)
      {
        _stepsSinceSync = 0;
        _positionChanged = true;
      }
    }

    /// <summary>Progress into the step under way, as the share of it the client scales its first segment by.</summary>
    private float StartOffset() =>
      _path.Count == 0 ? 0f : Math.Clamp(_stepProgress / GroundDistance(Position, _path[0]), 0f, 1f);

    /// <summary>
    /// The longest prefix of <paramref name="requested"/> walkable one step at a time from <paramref name="start"/>.
    /// Each step's height comes from the ground, never from the client.
    /// </summary>
    private List<Vec3> WalkableSteps(Vec3 start, List<Vec3> requested)
    {
      var walkable = new List<Vec3>(requested.Count);
      var from = start;

      foreach (var tile in requested)
      {
        if (!IsAdjacent(from, tile))
        {
          break;
        }

        var gate = _closedGateAt(tile.X, tile.Y);
        if (gate != null)
        {
          RefusedAtGate = gate;
          break;
        }

        if (!CanStep(from, tile, out var landing))
        {
          break;
        }

        var next = new Vec3 { X = tile.X, Y = tile.Y, Z = (long)Math.Round(landing) };
        walkable.Add(next);
        from = next;
      }

      return walkable;
    }

    /// <summary>The map's step rule, and no story gate on the tile stepped onto.</summary>
    private bool CanStep(Vec3 from, Vec3 to, out double landing)
    {
      landing = double.NaN;
      return _closedGateAt(to.X, to.Y) == null && _map.CanStep(from.X, from.Y, from.Z, to.X, to.Y, out landing);
    }

    private static bool IsAdjacent(Vec3 from, Vec3 to)
    {
      var dx = Math.Abs(to.X - from.X);
      var dy = Math.Abs(to.Y - from.Y);
      return dx <= 1 && dy <= 1 && dx + dy > 0;
    }

    private static bool SameColumn(Vec3 a, Vec3 b) => a.X == b.X && a.Y == b.Y;

    private static float GroundDistance(Vec3 from, Vec3 to)
    {
      double dx = to.X - from.X;
      double dy = to.Y - from.Y;
      return (float)Math.Sqrt(dx * dx + dy * dy);
    }
  }
}
