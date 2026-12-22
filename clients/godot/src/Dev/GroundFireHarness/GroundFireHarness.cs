using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Godot;

namespace BestiaBehemothClient.Dev
{
  /// <summary>
  /// A stage for judging a grass fire from every angle the game's camera allows: a meadow with a slope, drawn by the
  /// game's own terrain and grass renderers, burning by the server's own spreading rule.
  /// </summary>
  /// <remarks>
  /// Interactive, starting a new fire whenever the last one is out:
  /// <c>godot --path clients/godot/src res://Dev/GroundFireHarness/GroundFireHarness.tscn -- [--hour=13] [--wind=3]
  /// [--pitch=-60] [--distance=20] [--seed=1] [--scar=15]</c>. Dragging turns the camera and the wheel zooms. A
  /// <c>--scar</c> under 15 is one that has begun to heal.
  /// With <c>--out=DIR</c> it saves <see cref="Views"/> at every second in <c>--times=3,7</c>, prints what each costs
  /// the GPU and quits; add <c>--disable-vsync</c> before the scene for that. Not <c>--fixed-fps</c>: the flames burn on
  /// <see cref="GroundFireClock"/>, which runs in real time.
  /// </remarks>
  public partial class GroundFireHarness : Node3D, IGroundFireSink
  {
    private const int ChunkSize = 32;
    private const int ChunkHeight = 64;
    private const int RadiusChunks = 2;

    private const byte Dirt = 11;
    private const byte Grass = 13;

    private const double Plain = 24.5;
    private const double SlopeRise = 0.5;
    private const int SlopeFrom = -12;

    // The server's `GroundFireConfig`, on dry grass.
    private const float StepSeconds = 0.6f;
    private const int BurnSteps = 8;
    private const double BaseIgnition = 0.35 * 0.8 * 0.7;
    private const double WindGain = 3.0;
    private const double WindReferenceSpeed = 12.0;

    /// <summary>The fire is kept inside the stage, which ends 64 m from its middle.</summary>
    private const int FirebreakRadius = 40;

    private const int WarmupFrames = 90;

    /// <summary>How many frames the printed GPU time of a view is averaged over.</summary>
    private const int TimedFrames = 24;

    private const float RestartAfterSeconds = 7f;

    /// <summary>What a capture shows: the game camera's shallowest, usual and steepest look.</summary>
    private static readonly (string Name, float Pitch, float Distance)[] Views =
    {
      ("low", -35f, 14f), ("mid", -55f, 20f), ("top", -80f, 20f), ("far", -70f, 40f)
    };

    private readonly Dictionary<string, string> _args = new();
    private readonly Dictionary<Vector2I, int> _burning = new();
    private readonly HashSet<Vector2I> _burnt = new();
    private readonly List<FireCell> _cells = new();

    private TerrainRenderer _terrain;
    private TerrainGrass _grass;
    private Camera3D _camera;
    private ClientGroundFire _fire;
    private RandomNumberGenerator _random;
    private Vector3 _wind;
    private float _pitch;
    private float _yaw;
    private float _distance;
    private float _nextStepAt;
    private float _outAt;
    private int _scar;
    private bool _lit;

    public override void _Ready()
    {
      foreach (var arg in OS.GetCmdlineUserArgs())
      {
        var parts = arg.TrimStart('-').Split('=', 2);
        _args[parts[0]] = parts.Length > 1 ? parts[1] : "true";
      }

      // The terrain hands the real mouse to a MouseManager, and there is none here.
      GetViewport().PhysicsObjectPicking = false;

      _camera = GetNode<Camera3D>("Camera3D");
      _terrain = new TerrainRenderer { Name = "Terrain" };
      AddChild(_terrain);
      _grass = new TerrainGrass { Name = "Grass" };
      AddChild(_grass);
      _terrain.Grass = _grass;
      _fire = new ClientGroundFire(ChunkSize, this);

      _random = new RandomNumberGenerator { Seed = (ulong)Float("seed", 1f) };
      _wind = new Vector3(0.84f, 0f, 0.54f) * Float("wind", 3f);
      _pitch = Float("pitch", -60f);
      _yaw = Float("yaw", 0f);
      _distance = Float("distance", 20f);
      _scar = (int)Float("scar", GroundLayerCells.MaxLevel);

      AnchorClock(Float("hour", 13f));
      BuildGround();
      Aim();

      if (_args.TryGetValue("out", out var outDir))
      {
        _ = Capture(outDir, _args.GetValueOrDefault("times", "3,7"));
      }
      else
      {
        Ignite();
      }
    }

    public override void _Process(double delta)
    {
      RenderingServer.GlobalShaderParameterSet("weather_wind", _wind);

      if (!_lit)
      {
        return;
      }

      _fire.Sweep(GroundFireClock.Now);

      if (_burning.Count == 0)
      {
        if (GroundFireClock.Now - _outAt > RestartAfterSeconds && !_args.ContainsKey("out"))
        {
          Ignite();
        }

        return;
      }

      if (GroundFireClock.Now >= _nextStepAt)
      {
        _nextStepAt += StepSeconds;
        _outAt = GroundFireClock.Now;
        Spread();
        Send();
      }
    }

    public override void _UnhandledInput(InputEvent @event)
    {
      if (@event is InputEventMouseMotion { ButtonMask: not 0 } motion)
      {
        _yaw -= motion.Relative.X * 0.3f;
        _pitch = Mathf.Clamp(_pitch - motion.Relative.Y * 0.3f, -80f, -35f);
        Aim();
      }
      else if (@event is InputEventMouseButton { Pressed: true } button)
      {
        var notch = button.ButtonIndex switch { MouseButton.WheelUp => 1f / 1.1f, MouseButton.WheelDown => 1.1f, _ => 1f };
        _distance = Mathf.Clamp(_distance * notch, 10f, 45f);
        Aim();
      }
    }

    public void FireChanged(ChunkKey column)
    {
      _fire.CellsOf(column, _cells);
      _terrain.WriteGroundFire(column, _cells);
    }

    private async Task Capture(string outDir, string times)
    {
      Directory.CreateDirectory(outDir);
      RenderingServer.ViewportSetMeasureRenderTime(GetViewport().GetViewportRid(), true);
      do
      {
        await Frames(1);
      }
      while (!_terrain.IsIdle || _grass.PendingChunks > 0);
      await Frames(WarmupFrames);

      Ignite();
      var ignited = GroundFireClock.Now;
      foreach (var time in times.Split(',').Select(value => double.Parse(value, CultureInfo.InvariantCulture)))
      {
        while (GroundFireClock.Now - ignited < time)
        {
          await Frames(1);
        }

        foreach (var (name, pitch, distance) in Views)
        {
          (_pitch, _distance) = (pitch, distance);
          Aim();
          await Frames(4);
          GetViewport().GetTexture().GetImage().SavePng(Path.Combine(outDir, $"{time:0.0}s_{name}.png"));

          var gpu = 0.0;
          for (var frame = 0; frame < TimedFrames; frame++)
          {
            await Frames(1);
            gpu += RenderingServer.ViewportGetMeasuredRenderTimeGpu(GetViewport().GetViewportRid()) / TimedFrames;
          }

          GD.Print($"{time:0.0}s {name}: {gpu:0.00} ms GPU, {_burning.Count} cells alight");
        }
      }

      GetTree().Quit();
    }

    private void Aim()
    {
      var focus = new Vector3(0f, (float)Plain + 0.5f, 0f);
      _grass.SetFocusAt(focus);
      _terrain.SetCollisionAnchorAt(focus);

      var basis = Basis.FromEuler(new Vector3(Mathf.DegToRad(_pitch), Mathf.DegToRad(_yaw), 0f));
      _camera.GlobalTransform = new Transform3D(basis, focus + basis.Z * _distance);
    }

    private void Ignite()
    {
      foreach (var cell in _burnt)
      {
        _terrain.SetGroundLevel(cell.X, cell.Y, GroundLayers.ChannelOf(GroundLayers.Id.Scorched), 0);
      }

      _burnt.Clear();
      _nextStepAt = GroundFireClock.Now + StepSeconds;
      _lit = true;

      for (var y = -1; y <= 1; y++)
      {
        for (var x = -1; x <= 1; x++)
        {
          _burning[new Vector2I(x, y)] = 0;
        }
      }

      Send();
    }

    /// <summary>One step of the server's <c>GroundFireService.advance</c>.</summary>
    private void Spread()
    {
      var speed = _wind.Length();
      var strength = Math.Clamp(speed / WindReferenceSpeed, 0.0, 1.0);
      var caught = new HashSet<Vector2I>();

      foreach (var (cell, steps) in _burning.ToArray())
      {
        if (steps + 1 >= BurnSteps)
        {
          _burning.Remove(cell);
          _burnt.Add(cell);
          _terrain.SetGroundLevel(cell.X, cell.Y, GroundLayers.ChannelOf(GroundLayers.Id.Scorched), _scar);
          continue;
        }

        _burning[cell] = steps + 1;

        for (var dy = -1; dy <= 1; dy++)
        {
          for (var dx = -1; dx <= 1; dx++)
          {
            var next = cell + new Vector2I(dx, dy);
            if (_burning.ContainsKey(next) || _burnt.Contains(next) || next.Length() > FirebreakRadius)
            {
              continue;
            }

            var bearing = new Vector2(dx, dy).Normalized();
            var downwind = speed > 0f ? Math.Max(0.0, bearing.Dot(new Vector2(_wind.X, _wind.Z) / speed)) : 0.0;
            if (_random.Randf() < BaseIgnition * (1.0 + WindGain * downwind * strength))
            {
              caught.Add(next);
            }
          }
        }
      }

      foreach (var cell in caught)
      {
        _burning[cell] = 0;
      }
    }

    private void Send()
    {
      for (var chunkY = -RadiusChunks; chunkY <= RadiusChunks; chunkY++)
      {
        for (var chunkX = -RadiusChunks; chunkX <= RadiusChunks; chunkX++)
        {
          var mask = new byte[ChunkSize * ChunkSize / 8];
          foreach (var cell in _burning.Keys)
          {
            var local = cell - new Vector2I(chunkX, chunkY) * ChunkSize;
            if (local.X is >= 0 and < ChunkSize && local.Y is >= 0 and < ChunkSize)
            {
              var index = local.Y * ChunkSize + local.X;
              mask[index >> 3] |= (byte)(1 << (index & 7));
            }
          }

          _fire.Apply(new ChunkKey(chunkX, chunkY, 0), mask, GroundFireClock.Now);
        }
      }
    }

    private void AnchorClock(float hour)
    {
      var clock = GetNode("/root/ConnectionManager").Get("world_clock").As<WorldClock>();
      _terrain.Clock = clock;
      clock.Anchor(new WorldInfoSMSG
      {
        WorldAgeBestiaSeconds = hour * 3600.0,
        TimeSpeedFactor = 0.0001,
        HoursPerDay = 24,
        DaysPerMonth = 30,
        MonthsPerYear = 4,
        NightEndHour = 4,
        DawnEndHour = 6,
        DuskStartHour = 20,
        NightStartHour = 22
      });
    }

    private void BuildGround()
    {
      var store = new ClientChunkStore();
      var keys = new List<ChunkKey>();
      for (var chunkY = -RadiusChunks; chunkY <= RadiusChunks; chunkY++)
      {
        for (var chunkX = -RadiusChunks; chunkX <= RadiusChunks; chunkX++)
        {
          var key = new ChunkKey(chunkX, chunkY, 0);
          store.Put(key, BuildChunk(chunkX, chunkY), 1);
          keys.Add(key);
        }
      }

      _terrain.Configure(store, null);
      keys.ForEach(_terrain.Invalidate);
    }

    private static VoxelChunk BuildChunk(int chunkX, int chunkY)
    {
      var blocks = new byte[ChunkSize * ChunkSize * ChunkHeight];
      var occupancy = new byte[ChunkSize * ChunkSize * ChunkHeight];

      for (var localY = 0; localY < ChunkSize; localY++)
      {
        for (var localX = 0; localX < ChunkSize; localX++)
        {
          var elevation = ElevationAt(chunkY * ChunkSize + localY);
          var top = (int)Math.Floor(elevation);
          var offset = (localY * ChunkSize + localX) * ChunkHeight;

          Array.Fill(blocks, Dirt, offset, top);
          Array.Fill(occupancy, (byte)255, offset, top);
          blocks[offset + top] = Grass;
          occupancy[offset + top] = (byte)Math.Clamp((int)Math.Round((elevation - top) * 255.0), 1, 255);
        }
      }

      return new VoxelChunk(chunkX, chunkY, 0, ChunkSize, ChunkHeight, blocks, occupancy);
    }

    /// <summary>Flat, but for a slope at the back.</summary>
    private static double ElevationAt(int y) => Plain + Math.Clamp(SlopeFrom - y, 0, 20) * SlopeRise;

    private async Task Frames(int count)
    {
      for (var i = 0; i < count; i++)
      {
        await ToSignal(RenderingServer.Singleton, RenderingServer.SignalName.FramePostDraw);
      }
    }

    private float Float(string name, float fallback) =>
      _args.TryGetValue(name, out var value) ? float.Parse(value, CultureInfo.InvariantCulture) : fallback;
  }
}
