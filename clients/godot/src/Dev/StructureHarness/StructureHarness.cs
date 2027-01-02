using System.Collections.Generic;
using System.Linq;
using System.Text.Json;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;

namespace BestiaBehemothClient.Dev
{
  /// <summary>
  /// Town buildings, loose building pieces and crafting stations, drawn by the game's own renderer.
  /// </summary>
  /// <remarks>
  /// <c>DISPLAY=:0 godot --path clients/godot/src res://Dev/StructureHarness/StructureHarness.tscn --
  /// [--view=street|door|inside|upstairs|roof|pieces|stations|sites] [--prefabs=1,2,20] [--gap=5] [--opened=SECONDS]
  /// [--game-light] [--wet=1] [--snow] [--out=DIR]</c>. Several views, comma separated, are written one after the
  /// other. The first prefab is the one the inside and upstairs views open, and <c>--opened</c> stops them that long
  /// after the player went in. The green tiles in the door view are the cells the server lets a body through. A player
  /// lies in the first bed and a resident in the second. The sites view has the stations half built, and in front of
  /// them as their kits show them.
  /// </remarks>
  public partial class StructureHarness : Node3D
  {
    private const string DefaultGap = "5";
    private const float FullyOpened = 10f;

    /// <summary>zone-server's <c>StaticEntityKind</c> ordinal.</summary>
    private const int BedKind = 129;
    private const byte GroundBlock = 11;

    /// <summary>The stations with a model, and their heights in <c>prop-kinds.yml</c>.</summary>
    private static readonly (string Kind, float Height)[] Stations =
    {
      ("WORKBENCH", 1f), ("FORGE", 2f), ("GEM_CUT_STATION", 1f), ("ALCHEMY_LABORATORY", 2f)
    };

    private const int StationSpacing = 5;

    private readonly Dictionary<string, string> _args = new();
    private StaticEntityRenderer _renderer;
    private Camera3D _camera;
    private Node3D _marks;

    public override async void _Ready()
    {
      foreach (var arg in OS.GetCmdlineUserArgs())
      {
        var parts = arg.TrimStart('-').Split('=', 2);
        _args[parts[0]] = parts.Length > 1 ? parts[1] : "true";
      }

      HarnessWeather.Apply(this, _args);
      BuildStage();
      _renderer = new StaticEntityRenderer();
      AddChild(_renderer);
      _renderer.Configure(FlatGround(), null);

      foreach (var view in _args.GetValueOrDefault("view", "street").Split(','))
      {
        Show(view);
        if (_args.TryGetValue("out", out var directory))
        {
          await ToSignal(GetTree().CreateTimer(1.0), SceneTreeTimer.SignalName.Timeout);
          GetViewport().GetTexture().GetImage().SavePng($"{directory}/structures_{view}.png");
          var draws = RenderingServer.GetRenderingInfo(RenderingServer.RenderingInfo.TotalDrawCallsInFrame);
          var triangles = RenderingServer.GetRenderingInfo(RenderingServer.RenderingInfo.TotalPrimitivesInFrame);
          GD.Print($"[structure-harness] {view}: {draws} draws, {triangles} triangles, shadows included");
        }
      }

      if (_args.ContainsKey("out"))
      {
        GetTree().Quit();
      }
    }

    private void Show(string view)
    {
      _marks?.QueueFree();
      _marks = new Node3D();
      AddChild(_marks);
      _renderer.SetCutaway(null, Vector3.Zero, FullyOpened);

      if (view == "pieces")
      {
        Draw(LoosePieces(), new List<PitchedRoof.Spec>(), NoPieces);
        LookFrom(new Vector3(6, 6, 17), new Vector3(6, 1.2f, 3));
        return;
      }

      if (view is "stations" or "sites")
      {
        ShowStations(built: view == "stations");
        return;
      }

      var prefabs = _args.GetValueOrDefault("prefabs", view == "street" ? "1,2,20,15" : "1").Split(',').Select(int.Parse);
      var pieces = new List<PrefabCatalogue.Piece>();
      var roofs = new List<PitchedRoof.Spec>();
      var undrawn = new List<PrefabCatalogue.Piece>();
      var gap = int.Parse(_args.GetValueOrDefault("gap", DefaultGap));
      BuildingFootprint first = null;
      var x = 0L;
      foreach (var id in prefabs)
      {
        if (!PrefabCatalogue.Shared.TryGet(id, out var prefab))
        {
          GD.PushError($"[structure-harness] no prefab {id}");
          continue;
        }

        // Turned twice, a house looks to z+, where the camera stands. Its cell (0, 0) is then the far corner.
        var originX = x + prefab.Width - 1;
        var pitched = PrefabCatalogue.RoofsOf(prefab, originX, 0, 0, 2);
        roofs.AddRange(pitched);
        first ??= BuildingFootprint.Of(prefab, new ChunkStructuresSMSG.PrefabPlacement(id, 2, originX, 0, 0));
        var byDrawn = PrefabCatalogue.Place(prefab, originX, 0, 0, 2)
          .ToLookup(p => pitched.Count == 0 || p.Kind != StructurePieces.Roof);
        pieces.AddRange(byDrawn[true]);
        undrawn.AddRange(byDrawn[false]);
        pieces.AddRange(PrefabCatalogue.Place(prefab with { Pieces = BedsOf(id) }, originX, 0, 0, 2));
        x += prefab.Width + gap;
      }

      Draw(pieces, roofs, undrawn);
      var door = pieces.First(p => p.Kind == StructurePieces.Doorway);
      var middle = new Vector3(door.X, 0, door.Y + 1);
      MarkOpenCells(door);
      LayBodiesInBeds(pieces);

      switch (view)
      {
        case "door":
          AddBody(middle + new Vector3(0.5f, 0, 1.5f));
          LookFrom(middle + new Vector3(-3.5f, 2.6f, 7f), middle + new Vector3(0, 1.4f, 0));
          break;
        case "inside":
          var stand = middle + new Vector3(0, 0, -3.5f);
          AddBody(stand);
          Open(first, stand);
          LookFrom(stand + new Vector3(-4, 11, 9), stand);
          break;
        case "upstairs":
          var landing = middle + new Vector3(0, 3.5f, -4.5f);
          AddBody(landing);
          Open(first, landing);
          LookFrom(landing + new Vector3(-3, 12, 9), landing);
          break;
        case "roof":
          LookFrom(middle + new Vector3(-9, 13, 9), middle + new Vector3(0, 3f, -4f));
          break;
        default:
          AddBody(middle + new Vector3(0.5f, 0, 2f));
          var width = x - gap;
          LookFrom(new Vector3(width * 0.3f, 9, width * 0.62f + 4), new Vector3(width / 2f, 2.5f, -3));
          break;
      }
    }

    private void Open(BuildingFootprint building, Vector3 player) =>
      _renderer.SetCutaway(building, player, _args.GetValueOrDefault("opened", $"{FullyOpened}").ToFloat());

    private void ShowStations(bool built)
    {
      var builder = new PropVisualBuilder();
      var stations = Stations.Select((station, index) => new ChunkStaticEntitiesSMSG.Entry
      {
        EntityId = index + 1,
        Kind = builder.KindByName(station.Kind),
        Position = new Vector3I(index * StationSpacing, 0, 0),
        Height = station.Height
      }).ToList();
      Draw(built ? stations : new List<ChunkStaticEntitiesSMSG.Entry>(), new List<PitchedRoof.Spec>());

      foreach (var station in stations)
      {
        var middle = new Vector3(station.Position.X + 0.5f, 0, 0.5f);
        AddBody(middle + new Vector3(StationSpacing / 2f, 0, 0));
        if (!built)
        {
          AddSite(builder, station.Kind, middle, progress: 0.5f);
          AddSite(builder, station.Kind, middle + new Vector3(0, 0, 4), progress: 0f);
        }
      }

      var centre = new Vector3((Stations.Length - 1) * StationSpacing / 2f + 1.5f, 0.8f, built ? 0.5f : 2f);
      LookFrom(centre + (built ? new Vector3(0, 3.5f, 8) : new Vector3(0, 6, 9.5f)), centre);
    }

    private void AddSite(PropVisualBuilder builder, int kind, Vector3 at, float progress)
    {
      var site = builder.BuildConstruction(kind);
      ((ShaderMaterial)((MeshInstance3D)site).MaterialOverride).SetShaderParameter("progress", progress);
      site.Position += at;
      _marks.AddChild(site);
    }

    private static readonly List<PrefabCatalogue.Piece> NoPieces = new();

    /// <param name="undrawn">The flat roof pieces under the pitched roofs, which still keep the rain out.</param>
    private void Draw(
      List<PrefabCatalogue.Piece> pieces, List<PitchedRoof.Spec> roofs, List<PrefabCatalogue.Piece> undrawn)
    {
      _renderer.Structures = new StructureCells();
      _renderer.Structures.ReplaceColumn(new ChunkKey(0, 0, 0), EntriesOf(pieces.Concat(undrawn)));
      Draw(EntriesOf(pieces), roofs);
    }

    private static List<ChunkStaticEntitiesSMSG.Entry> EntriesOf(IEnumerable<PrefabCatalogue.Piece> pieces) =>
      pieces.Select((piece, index) => new ChunkStaticEntitiesSMSG.Entry
      {
        EntityId = index + 1,
        Kind = piece.Kind,
        Variant = piece.Variant,
        Position = new Vector3I((int)piece.X, (int)piece.Z, (int)piece.Y),
        Yaw = piece.Turns * Mathf.Pi / 2f,
        Height = 1f
      }).ToList();

    private void Draw(List<ChunkStaticEntitiesSMSG.Entry> entries, List<PitchedRoof.Spec> roofs)
    {
      var batch = ChunkStaticEntitiesSMSG.FromProto(
        new global::Protocol.ChunkStaticEntitiesSMSG { Pos = new global::Protocol.ChunkPos() });
      _renderer.SetRoofs(batch.Key, roofs);
      _renderer.Apply(batch.With(entries));
    }

    /// <summary>A prefab's bed spots as pieces. The server sends the beds themselves, so the catalogue leaves them out.</summary>
    private static List<PrefabCatalogue.Piece> BedsOf(int prefabId)
    {
      using var document = JsonDocument.Parse(FileAccess.GetFileAsString(PrefabCatalogue.ResourcePath));
      var prefab = document.RootElement.EnumerateArray().Single(e => e.GetProperty("id").GetInt32() == prefabId);

      return prefab.GetProperty("anchors").EnumerateArray()
        .Where(anchor => anchor[0].GetString() == "BED")
        .Select(anchor => new PrefabCatalogue.Piece(
          BedKind, anchor[1].GetInt32(), anchor[2].GetInt32(), anchor[3].GetInt32(), anchor[4].GetInt32()))
        .ToList();
    }

    private void LayBodiesInBeds(List<PrefabCatalogue.Piece> pieces)
    {
      var beds = Enumerable.Range(0, pieces.Count).Where(i => pieces[i].Kind == BedKind).Select(i => _renderer.NodeOf(i + 1)).ToList();
      if (beds.Count > 0)
      {
        LayDown("res://Game/Master/MaleBody/MaleBody.tscn", beds[0].GetNode<Node3D>("LieSpot"), "bed/Lie_Idle");
      }

      if (beds.Count > 1)
      {
        LayDown("res://Game/Entity/Visual/TownsfolkVisual/TownsfolkVisual.tscn", beds[1].GetNode<Node3D>("Mattress"), "Sleep");
      }
    }

    private void LayDown(string scene, Node3D spot, string clip)
    {
      var body = GD.Load<PackedScene>(scene).Instantiate<Node3D>();
      _marks.AddChild(body);
      body.GlobalTransform = spot.GlobalTransform;
      ((AnimationPlayer)body.FindChildren("*", nameof(AnimationPlayer), true, false)[0]).Play(clip);
    }

    /// <summary>Ground up to height 0, for the renderer to stand props on.</summary>
    private static ClientChunkStore FlatGround()
    {
      var store = new ClientChunkStore();
      for (var x = -1; x <= 3; x++)
      {
        for (var y = -1; y <= 0; y++)
        {
          store.Put(new ChunkKey(x, y, 0), FilledChunk(x, y, 0, blockId: 0), 0);
          store.Put(new ChunkKey(x, y, -1), FilledChunk(x, y, -1, GroundBlock), 0);
        }
      }

      return store;
    }

    private static VoxelChunk FilledChunk(int x, int y, int z, byte blockId)
    {
      const int volume = WorldLayout.ChunkSize * WorldLayout.ChunkSize * WorldLayout.ChunkHeight;
      var blocks = Enumerable.Repeat(blockId, volume).ToArray();
      var occupancy = Enumerable.Repeat(blockId == 0 ? (byte)0 : byte.MaxValue, volume).ToArray();

      return new VoxelChunk(x, y, z, WorldLayout.ChunkSize, WorldLayout.ChunkHeight, blocks, occupancy);
    }

    /// <summary>What a player's kits build: a wall with a doorway, a floor on it, stairs up to it.</summary>
    private static List<PrefabCatalogue.Piece> LoosePieces() => new()
    {
      new(StructurePieces.Wall, 0, 4, 0, 3),
      new(StructurePieces.Doorway, 3, 4, 0, 3),
      new(StructurePieces.Wall, 5, 4, 0, 3),
      new(StructurePieces.Floor, 0, 3, 3, 0),
      new(StructurePieces.Floor, 2, 3, 3, 0),
      new(StructurePieces.Floor, 4, 3, 3, 0),
      new(StructurePieces.Stairs, 12, 3, 0, 2),
      new(StructurePieces.Wall, 11, 6, 0, 0),
      new(StructurePieces.Floor, 0, 8, 0, 0),
      new(StructurePieces.Roof, 4, 8, 0, 0)
    };

    private void MarkOpenCells(PrefabCatalogue.Piece doorway)
    {
      var cells = StructurePieces.Rasterize(doorway.Kind, doorway.X, doorway.Y, doorway.Z, doorway.Turns);
      foreach (var cell in cells.Where(c => c.Edges == 0 && c.Z == doorway.Z))
      {
        _marks.AddChild(new MeshInstance3D
        {
          Mesh = new BoxMesh { Size = new Vector3(0.94f, 0.02f, 0.94f) },
          MaterialOverride = new StandardMaterial3D { AlbedoColor = new Color(0.1f, 0.9f, 0.3f) },
          Position = new Vector3(cell.X + 0.5f, 0.02f, cell.Y + 0.5f)
        });
      }
    }

    private void AddBody(Vector3 at)
    {
      var body = GD.Load<PackedScene>("res://Game/Master/MaleBody/male_body.glb").Instantiate<Node3D>();
      body.Position = at;
      _marks.AddChild(body);
    }

    private void LookFrom(Vector3 from, Vector3 at)
    {
      _camera.Position = from;
      _camera.LookAt(at);
    }

    private void BuildStage()
    {
      if (_args.ContainsKey("game-light"))
      {
        AddChild(GD.Load<PackedScene>("res://Game/Environment/Environment.tscn").Instantiate());
      }
      else
      {
        AddPlainLight();
      }

      AddChild(new MeshInstance3D
      {
        Mesh = new PlaneMesh { Size = new Vector2(240, 160) },
        MaterialOverride = new StandardMaterial3D { AlbedoColor = new Color(0.3f, 0.45f, 0.22f) },
        Position = new Vector3(20, 0, 0)
      });
      _camera = new Camera3D { Current = true, Fov = 50 };
      AddChild(_camera);
    }

    private void AddPlainLight()
    {
      AddChild(new WorldEnvironment
      {
        Environment = new Godot.Environment
        {
          BackgroundMode = Godot.Environment.BGMode.Color,
          BackgroundColor = new Color(0.62f, 0.75f, 0.9f),
          AmbientLightSource = Godot.Environment.AmbientSource.Color,
          AmbientLightColor = new Color(0.62f, 0.66f, 0.72f),
          TonemapMode = Godot.Environment.ToneMapper.Filmic
        }
      });
      AddChild(new DirectionalLight3D { RotationDegrees = new Vector3(-48, 40, 0), ShadowEnabled = true });
    }
  }
}
