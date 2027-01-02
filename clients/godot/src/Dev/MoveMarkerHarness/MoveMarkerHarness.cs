using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Threading.Tasks;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Godot;

namespace BestiaBehemothClient.Dev
{
  /// <summary>
  /// A stage for judging the move marker, or the marker of a skill's area, on every kind of ground it has to stand out
  /// from: meadow, sand, snow, stone, a slope and a pond, drawn by the game's own terrain and grass renderers.
  /// </summary>
  /// <remarks>
  /// Interactive, with a click standing in for a walk order:
  /// <c>godot --path clients/godot/src res://Dev/MoveMarkerHarness/MoveMarkerHarness.tscn -- [--at=sand] [--hour=13]
  /// [--color=gold] [--distance=14] [--pitch=-45]</c>. With <c>--out=DIR</c> it saves the brackets, the click and the
  /// goal on every ground as <c>ground_moment.png</c> and quits; add <c>--fixed-fps 60</c> before the scene for that.
  /// <c>--area=TILES[+STRAY]</c> lays an area marker there instead, the red one with <c>--harmful</c>.
  /// <c>--own=STYLE</c> stands the player's own master there instead, highlighted as <c>OwnHighlight.Style</c> numbers it.
  /// </remarks>
  public partial class MoveMarkerHarness : Node3D
  {
    private const int ChunkSize = 32;
    private const int ChunkHeight = 64;
    private const int RadiusChunks = 2;

    private const byte Water = 1;
    private const byte Stone = 7;
    private const byte Sand = 10;
    private const byte Dirt = 11;
    private const byte Grass = 13;
    private const byte Snow = 15;

    private const double Plain = 24.5;
    private const double PondBed = 22.4;
    private const int PondTop = 24;
    private const double SlopeRise = 0.7;

    private const int WarmupFrames = 90;

    /// <summary>The seconds after the click at which a shot is taken, by the moment it shows.</summary>
    private static readonly (string Moment, float Seconds)[] Moments = { ("click", 0.1f), ("close", 0.25f), ("goal", 0.9f) };

    /// <summary>The tile each ground is judged on, in Godot's x and z.</summary>
    private static readonly Dictionary<string, Vector2I> Grounds = new()
    {
      ["grass"] = new Vector2I(-24, 0),
      ["sand"] = new Vector2I(-8, 0),
      ["snow"] = new Vector2I(8, 0),
      ["stone"] = new Vector2I(24, 0),
      ["slope"] = new Vector2I(-24, -16),
      ["water"] = new Vector2I(-8, 16)
    };

    private readonly Dictionary<string, string> _args = new();

    private TerrainRenderer _terrain;
    private TerrainGrass _grass;
    private Camera3D _camera;
    private Node3D _marker;
    private Node3D _areaMarker;

    /// <summary>Null unless it is what the stage shows.</summary>
    private Node3D _ownHighlight;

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

      _marker = GetNode<Node3D>("MoveMarker");
      _marker.Set("water_level", (float)PondTop);
      _marker.Connect("ordered", Callable.From<Vector3>(at => _grass.Brush(at, at, 0.8f)));

      _areaMarker = GetNode<Node3D>("AreaMarker");
      _areaMarker.Visible = _args.ContainsKey("area");
      if (_areaMarker.Visible)
      {
        _marker.QueueFree();
        _areaMarker.Set("water_level", (float)PondTop);
        _areaMarker.Call("show_area", _args["area"], _args.ContainsKey("harmful"));
      }

      var ownHighlight = GetNode<Node3D>("OwnHighlight");
      if (_args.ContainsKey("own"))
      {
        _marker.QueueFree();
        GetNode<Node3D>("Body").Visible = false;
        _ownHighlight = ownHighlight;
        _ownHighlight.Set("water_level", (float)PondTop);
        _ownHighlight.Call("show_master", (int)Float("own", 3.0f));
      }
      else
      {
        ownHighlight.QueueFree();
      }

      if (_args.TryGetValue("color", out var color))
      {
        GD.Load<GDScript>("res://Settings/settings_manager.gd").Call("get_instance").AsGodotObject()
          .Set("move_marker_color", color);
      }

      AnchorClock(Float("hour", 13.0f));
      BuildGround();
      LookAt(_args.GetValueOrDefault("at", "grass"));

      if (_args.TryGetValue("out", out var outDir))
      {
        _ = Capture(outDir);
      }
    }

    private async Task Capture(string outDir)
    {
      Directory.CreateDirectory(outDir);

      foreach (var (ground, tile) in Grounds)
      {
        LookAt(ground);
        if (!_areaMarker.Visible && _ownHighlight == null)
        {
          _marker.Set("pointed_at", TileOf(tile));
        }

        do
        {
          await Frames(1);
        }
        while (!_terrain.IsIdle || _grass.PendingChunks > 0);
        await Frames(WarmupFrames);
        if (_areaMarker.Visible)
        {
          _areaMarker.Call("lay_again");
          await Frames(2);
          Save(outDir, ground, "area");
          continue;
        }

        if (_ownHighlight != null)
        {
          Save(outDir, ground, "own");
          continue;
        }

        Save(outDir, ground, "point");

        // The mouse has usually moved on by the time the body arrives.
        _marker.Call("order", TileOf(tile));
        var elapsed = 0.0;
        foreach (var (moment, seconds) in Moments)
        {
          while (elapsed < seconds)
          {
            await Frames(1);
            elapsed += GetProcessDeltaTime();
          }

          Save(outDir, ground, moment);
          _marker.Set("pointed_at", TileOf(tile + new Vector2I(2, 1)));
        }
      }

      GetTree().Quit();
    }

    private void Save(string outDir, string ground, string moment) =>
      GetViewport().GetTexture().GetImage().SavePng(Path.Combine(outDir, $"{ground}_{moment}.png"));

    private void LookAt(string ground)
    {
      var focus = TileOf(Grounds[ground]) + new Vector3(0.5f, 0.0f, 0.5f);
      _grass.SetFocusAt(focus);
      _terrain.SetCollisionAnchorAt(focus);

      var basis = Basis.FromEuler(new Vector3(Mathf.DegToRad(Float("pitch", -45.0f)), 0.0f, 0.0f));
      _camera.GlobalTransform = new Transform3D(basis, focus + basis.Z * Float("distance", 14.0f));

      // Standing half in front of the mark, which has to pass behind it and not over it.
      GetNode<Node3D>("Body").Position = focus + new Vector3(0.45f, 0.9f, 0.7f);
      _areaMarker.Position = focus;
      _ownHighlight?.Call("stand_at", focus);
    }

    private static Vector3 TileOf(Vector2I at) => new(at.X, (float)ElevationAt(at.X, at.Y), at.Y);

    private void AnchorClock(float hour)
    {
      GetNode("/root/ConnectionManager").Get("world_clock").As<WorldClock>()?.Anchor(new WorldInfoSMSG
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
          var x = chunkX * ChunkSize + localX;
          var y = chunkY * ChunkSize + localY;
          var elevation = ElevationAt(x, y);
          var top = (int)Math.Floor(elevation);
          var offset = (localY * ChunkSize + localX) * ChunkHeight;

          Array.Fill(blocks, Dirt, offset, top);
          Array.Fill(occupancy, (byte)255, offset, top);
          blocks[offset + top] = CapAt(x);
          occupancy[offset + top] = (byte)Math.Clamp((int)Math.Round((elevation - top) * 255.0), 1, 255);

          for (var z = top + 1; z < PondTop; z++)
          {
            blocks[offset + z] = Water;
            occupancy[offset + z] = 255;
          }
        }
      }

      return new VoxelChunk(chunkX, chunkY, 0, ChunkSize, ChunkHeight, blocks, occupancy);
    }

    /// <summary>Four strips side by side, each sixteen metres wide.</summary>
    private static byte CapAt(int x) => x switch
    {
      < -16 => Grass,
      < 0 => Sand,
      < 16 => Snow,
      _ => Stone
    };

    /// <summary>Flat, but for a slope at the back of the meadow and a pond at the front of the sand.</summary>
    private static double ElevationAt(int x, int y)
    {
      if (y < -10)
      {
        return Plain + Math.Min(-10 - y, 12) * SlopeRise;
      }

      return x is >= -14 and < -2 && y is >= 10 and < 24 ? PondBed : Plain;
    }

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
