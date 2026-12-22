using System.Collections.Generic;
using BestiaBehemothClient.Game.World.Mesh;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Draws the fire on burning ground: one multimesh per column, rebuilt whenever that column's cells change.
  /// </summary>
  public partial class GroundFlames : Node3D
  {
    private const string MaterialPath = "res://Game/VFX/GroundFire/GroundFlame.tres";

    /// <summary>How far a flame may stand from its cell's centre, in metres.</summary>
    private const float Jitter = 0.3f;

    private const float MinHeight = 1.2f;
    private const float MaxHeight = 2.4f;

    private readonly Dictionary<ChunkKey, MultiMeshInstance3D> _drawn = new();
    private readonly List<(Vector3 Base, FireCell Cell)> _bases = new();
    private readonly List<Vector3> _burning = new();

    private TopSurface _surface;
    private Godot.Mesh _mesh;
    private GroundSmoke _smoke;
    private GroundFireLights _lights;

    public WorldClock Clock { get; set; }

    public void Configure(ClientChunkStore store, ChunkWrap wrap)
    {
      _surface = new TopSurface(store, wrap);
      _mesh ??= FlameBox();
      _smoke ??= new GroundSmoke(this);
      _lights ??= new GroundFireLights(this);
      Clear();
    }

    public override void _Process(double delta) =>
      _lights?.Animate(GroundFireClock.Now, (float)delta, 1f - (float)(Clock?.Daylight ?? 1.0));

    /// <summary>Replaces what is drawn for one column. An empty list removes it.</summary>
    public void Write(ChunkKey column, IReadOnlyList<FireCell> cells)
    {
      CollectBases(column, cells);

      if (_bases.Count == 0)
      {
        Remove(column);
        return;
      }

      if (!_drawn.TryGetValue(column, out var node))
      {
        node = new MultiMeshInstance3D
        {
          Multimesh = new MultiMesh
          {
            TransformFormat = MultiMesh.TransformFormatEnum.Transform3D,
            UseCustomData = true,
            Mesh = _mesh
          },
          CastShadow = GeometryInstance3D.ShadowCastingSetting.Off
        };
        AddChild(node);
        _drawn[column] = node;
      }

      var multimesh = node.Multimesh;
      multimesh.InstanceCount = _bases.Count;

      var low = float.PositiveInfinity;
      var high = float.NegativeInfinity;
      var instance = 0;

      foreach (var (ground, cell) in _bases)
      {
        var seed = Hash(ground);
        var offset = new Vector3((Unit(seed, 1) - 0.5f) * 2f * Jitter, 0f, (Unit(seed, 2) - 0.5f) * 2f * Jitter);
        var height = Mathf.Lerp(MinHeight, MaxHeight, Unit(seed, 3));

        multimesh.SetInstanceTransform(instance, new Transform3D(Basis.Identity, ground + offset));
        multimesh.SetInstanceCustomData(instance, new Color(cell.IgnitedAt, cell.OutAt, Unit(seed, 4), height));
        instance++;

        low = Mathf.Min(low, ground.Y);
        high = Mathf.Max(high, ground.Y);
      }

      // The shader builds each billboard itself, so the mesh's own bounds say nothing about where it draws.
      var corner = new Vector3(
        column.X * WorldLayout.ChunkSize - 2f, low - 1f, column.Y * WorldLayout.ChunkSize - 2f);
      node.CustomAabb = new Aabb(
        corner, new Vector3(WorldLayout.ChunkSize + 4f, high - low + MaxHeight + 3f, WorldLayout.ChunkSize + 4f));

      _burning.Clear();
      foreach (var (ground, cell) in _bases)
      {
        if (cell.IsBurning)
        {
          _burning.Add(ground);
        }
      }

      _smoke?.Write(column, _burning);
      _lights?.Write(column, _bases);
    }

    public void Clear()
    {
      foreach (var node in _drawn.Values)
      {
        node.QueueFree();
      }

      _drawn.Clear();
      _smoke?.Clear();
      _lights?.Clear();
    }

    private void Remove(ChunkKey column)
    {
      if (_drawn.Remove(column, out var node))
      {
        node.QueueFree();
      }

      _smoke?.Remove(column);
      _lights?.Remove(column);
    }

    /// <summary>The unit box <c>ground_flame.gdshader</c> shapes a flame in: its foot at 0, its sides at 1.</summary>
    private static BoxMesh FlameBox() => new()
    {
      Size = new Vector3(2f, 1f, 2f),
      Material = GD.Load<Material>(MaterialPath)
    };

    /// <summary>Where each recorded cell's ground is, skipping cells whose chunk has not arrived yet.</summary>
    private void CollectBases(ChunkKey column, IReadOnlyList<FireCell> cells)
    {
      _bases.Clear();

      if (_surface == null || cells.Count == 0)
      {
        return;
      }

      // The top surface is the only ground the server burns.
      _surface.Enter(column);

      const int size = WorldLayout.ChunkSize;
      foreach (var cell in cells)
      {
        if (_surface.TryCentreOf(cell.Index % size, cell.Index / size, out var centre))
        {
          _bases.Add((centre, cell));
        }
      }
    }

    /// <summary>The same flame on every client and after every rebuild, so a step does not reshuffle the fire.</summary>
    private static uint Hash(Vector3 ground)
    {
      var x = (uint)Mathf.FloorToInt(ground.X) * 73856093u ^ (uint)Mathf.FloorToInt(ground.Z) * 19349663u;
      x ^= x >> 16;
      x *= 0x7FEB352Du;
      x ^= x >> 15;
      x *= 0x846CA68Bu;
      x ^= x >> 16;

      return x;
    }

    /// <summary>One of several independent values in [0, 1) drawn from a seed.</summary>
    private static float Unit(uint seed, uint which)
    {
      var x = seed ^ (which * 0x9E3779B9u);
      x ^= x >> 15;
      x *= 0x2C1B3C6Du;
      x ^= x >> 12;

      return (x >> 8) * (1.0f / 16777216.0f);
    }
  }
}
