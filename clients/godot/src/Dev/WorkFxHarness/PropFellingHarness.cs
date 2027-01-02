using System.Collections.Generic;
using System.IO;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using Godot;

namespace BestiaBehemothClient.Dev
{
  /// <summary>
  /// Trees, a boulder and a forge, drawn by the game's own prop renderer, struck three times and then taken away the way the
  /// server does it: a tree by sending its column again with a stump, the others by naming them.
  /// </summary>
  /// <remarks>
  /// <c>godot --path clients/godot/src --fixed-fps 60 res://Dev/WorkFxHarness/PropFellingHarness.tscn --
  /// [--out=DIR --times=0.3,2.5]</c>. The blows land every second from 0 on and the props go at 3 s. Without
  /// <c>--out</c> it repeats.
  /// </remarks>
  public partial class PropFellingHarness : Node3D
  {
    private const int Tree = 0;
    private const int Boulder = 33;
    private const int Forge = 24;
    private const ulong BoulderId = 9;
    private const ulong ForgeId = 10;
    private const double GoneAfter = 3.0;
    private const double RepeatAfter = 7.0;

    private static readonly uint[] TreeVariants = { 0, 3, 6 };

    /// <summary>The game's own <c>PropWorkFx.tscn</c>.</summary>
    [Export] public Node3D Work { get; set; }

    [Export] public Camera3D Camera { get; set; }

    private readonly Dictionary<string, string> _args = new();
    private StaticEntityRenderer _renderer;
    private double _elapsed;
    private int _blows;
    private bool _gone;
    private int _shots;

    public override void _Ready()
    {
      foreach (var arg in OS.GetCmdlineUserArgs())
      {
        var parts = arg.TrimStart('-').Split('=', 2);
        _args[parts[0]] = parts.Length > 1 ? parts[1] : "true";
      }

      _renderer = new StaticEntityRenderer();
      AddChild(_renderer);
      Work.Set("props", _renderer);
      Camera.LookAt(new Vector3(13, 3, 8));
      Restart();
    }

    private void Restart()
    {
      _renderer.Apply(Batch(areFelled: false, firstId: 1));
      _elapsed = 0;
      _blows = 0;
      _gone = false;
    }

    public override void _Process(double delta)
    {
      _elapsed += delta;
      if (!_gone && _blows < 3 && _elapsed >= _blows)
      {
        _blows++;
        foreach (var id in new ulong[] { 1, 2, 3, BoulderId, ForgeId })
        {
          Work.Call("strike", id, _renderer.PositionOf((long)id).AsVector3() + new Vector3(-1, 0, 0.3f), 0.2);
        }
      }

      if (!_gone && _elapsed >= GoneAfter)
      {
        _gone = true;
        _renderer.RemoveEntity(new ChunkKey(0, 0, 0), (long)BoulderId);
        _renderer.RemoveEntity(new ChunkKey(0, 0, 0), (long)ForgeId);
        _renderer.Draw(new ChunkKey(0, 0, 0), Batch(areFelled: true, firstId: 101).Entries, replaces: true);
      }

      if (_args.ContainsKey("out"))
      {
        Capture();
      }
      else if (_elapsed >= RepeatAfter)
      {
        Restart();
      }
    }

    private async void Capture()
    {
      var times = _args["times"].SplitFloats(",");
      if (_shots >= times.Length || _elapsed < times[_shots])
      {
        return;
      }

      var shot = _shots++;
      await ToSignal(RenderingServer.Singleton, RenderingServer.SignalName.FramePostDraw);
      Directory.CreateDirectory(_args["out"]);
      GetViewport().GetTexture().GetImage().SavePng($"{_args["out"]}/{shot:00}_{times[shot]:0.00}.png");
      if (_shots >= times.Length)
      {
        GetTree().Quit();
      }
    }

    private static ChunkStaticEntitiesSMSG Batch(bool areFelled, ulong firstId)
    {
      var batch = new global::Protocol.ChunkStaticEntitiesSMSG { Pos = new global::Protocol.ChunkPos() };
      for (var i = 0; i < TreeVariants.Length; i++)
      {
        batch.Entries.Add(new global::Protocol.ChunkStaticEntitiesSMSG.Types.Entry
        {
          EntityId = firstId + (ulong)i,
          Kind = Tree,
          Variant = TreeVariants[i],
          LocalX = (uint)(4 + 7 * i),
          LocalY = 8,
          HeightDm = (uint)(50 + 20 * i),
          Growth = areFelled ? global::Protocol.GrowthStage.Stump : global::Protocol.GrowthStage.Grown
        });
      }

      if (!areFelled)
      {
        batch.Entries.Add(new global::Protocol.ChunkStaticEntitiesSMSG.Types.Entry
        {
          EntityId = BoulderId, Kind = Boulder, LocalX = 9, LocalY = 13, HeightDm = 14
        });
        batch.Entries.Add(new global::Protocol.ChunkStaticEntitiesSMSG.Types.Entry
        {
          EntityId = ForgeId, Kind = Forge, LocalX = 16, LocalY = 14, HeightDm = 20
        });
      }

      return ChunkStaticEntitiesSMSG.FromProto(batch);
    }
  }
}
