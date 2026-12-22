using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>
  /// Tears a body apart where it stands and keeps what is left of it, so the entity itself can go. One in
  /// <c>Game.tscn</c>, found by its group.
  /// </summary>
  [GlobalClass]
  public partial class GoreLayer : Node3D
  {
    private const string Group = "gore_layer";

    /// <summary>Farther from the camera a body dies like any other.</summary>
    private const float ReachMetres = 60.0f;

    private const float GroundAboveMetres = 1.0f;
    private const float GroundBelowMetres = 4.0f;

    /// <summary>The most things lying about at once. The oldest dissolve first.</summary>
    private const int MostPieces = 90;

    /// <summary>A cut-off sliver smaller than this is not worth a piece of its own.</summary>
    private const float LeastPieceMetres = 0.04f;

    /// <summary>By the name a species' <c>gore</c> has. A name without a style never comes apart.</summary>
    [Export] public Godot.Collections.Dictionary<string, GoreStyle> Styles { get; set; } = new();

    [Export(PropertyHint.Range, "1,60,0.5,suffix:s")] public double PieceSeconds { get; set; } = 10.0;

    /// <summary>How long the stains stay before they fade.</summary>
    [Export(PropertyHint.Range, "1,60,0.5,suffix:s")] public double StainSeconds { get; set; } = 10.0;

    private readonly LumpMeshes _lumps = new();
    private readonly List<GorePiece> _pieces = new();
    private GoreStains _stains;

    public override void _EnterTree() => AddToGroup(Group);

    public override void _Ready()
    {
      _stains = new GoreStains();
      AddChild(_stains);
      foreach (var style in Styles.Values)
      {
        _stains.Prepare(style.Masks);
      }
    }

    /// <summary>
    /// Tears <paramref name="body"/> apart. It is hidden once its pieces are cut, a frame or two from now.
    /// </summary>
    /// <param name="styleName">A key of <see cref="Styles"/>.</param>
    /// <param name="colour">What comes out of it, as <c>#rrggbb</c>, or empty for the style's own.</param>
    /// <param name="away">Flat direction away from whoever struck, or zero.</param>
    /// <returns>false when the body cannot come apart and has to die the usual way.</returns>
    public bool Burst(Node3D body, string styleName, string colour, Vector3 away)
    {
      if (!Styles.TryGetValue(styleName, out var style) || !IsNearCamera(body.GlobalPosition) ||
          GroundUnder(body.GlobalPosition) is not { } ground || BodySnapshot.Of(body) is not { } snapshot)
      {
        return false;
      }

      TearApart(body, snapshot, style, colour.Length > 0 ? Color.FromHtml(colour) : style.Colour, away, ground);

      return true;
    }

    /// <summary>One body coming apart.</summary>
    private sealed record BurstOf(GoreStyle Style, BodySkin Skin, Color Colour, Vector3 Away)
    {
      /// <summary>What the style's shares are of. Not the length, or a snake would leave a lake.</summary>
      public float Width { get; } = Mathf.Pow(Skin.Size.X * Skin.Size.Y * Skin.Size.Z, 1.0f / 3.0f);

      /// <summary>A big body flies apart faster, but not in step with its size.</summary>
      public float Force => Mathf.Sqrt(Mathf.Max(Width, 0.3f));
    }

    /// <summary>One piece ready to become a mesh: the arrays by surface of the body, null where it has none of it.</summary>
    private sealed record CutPiece(Godot.Collections.Array[] Surfaces, Vector3 Middle, Vector3 Size);

    private async void TearApart(
      Node3D body, BodySnapshot snapshot, GoreStyle style, Color colour, Vector3 away, Vector3 ground)
    {
      var (count, roughness) = (style.Pieces, style.CutRoughness);
      var (skin, pieces) = await Task.Run(() =>
      {
        var skin = snapshot.ToSkin();
        return (skin, Cut(skin, count, roughness));
      });

      // The world may have been left in the meantime.
      if (!IsInstanceValid(this) || !IsInsideTree())
      {
        return;
      }

      if (IsInstanceValid(body))
      {
        body.Visible = false;
      }

      var burst = new BurstOf(style, skin, colour, away);
      ThrowPieces(burst, pieces, snapshot);
      ThrowLumps(burst);
      Spray(burst);
      if (style.PoolSize > 0.0f)
      {
        _stains.Spill(style.Masks, ground, style.PoolSize * burst.Width, burst.Colour, StainSeconds, onGrass: true);
      }
    }

    private static List<CutPiece> Cut(BodySkin skin, int count, float roughness)
    {
      var seeds = BodyShatter.SeedsOn(skin.Surfaces.SelectMany(surface => surface).ToList(), count, Random.Shared);
      var cut = new List<CutPiece>();
      foreach (var piece in new BodyShatter(seeds, roughness).Cut(skin.Surfaces).Where(piece => !piece.IsEmpty))
      {
        piece.Close();
        var bounds = BodySkin.BoundsOf(piece.Surfaces);
        if (bounds.Size.Length() < LeastPieceMetres)
        {
          continue;
        }

        var middle = bounds.GetCenter();
        cut.Add(new CutPiece(
          Array.ConvertAll(piece.Surfaces, surface => surface.Count > 0 ? BodySkin.ToArrays(surface, middle) : null),
          middle, bounds.Size));
      }

      return cut;
    }

    private void ThrowPieces(BurstOf burst, List<CutPiece> pieces, BodySnapshot snapshot)
    {
      var inside = GoreStyle.Or(burst.Style.InsideColour, burst.Colour);
      foreach (var cut in pieces)
      {
        var mesh = new ArrayMesh();
        for (var surface = 0; surface < cut.Surfaces.Length; surface++)
        {
          if (cut.Surfaces[surface] != null)
          {
            mesh.AddSurfaceFromArrays(Mesh.PrimitiveType.Triangles, cut.Surfaces[surface]);
            mesh.SurfaceSetMaterial(mesh.GetSurfaceCount() - 1, snapshot.Materials[surface]);
          }
        }

        var piece = GorePiece.Of(mesh, cut.Size, burst.Style, Lifetime());
        piece.PaintInside(inside);
        if (snapshot.Eyes.VariantType != Variant.Type.Nil)
        {
          piece.ShowEyes(snapshot.Eyes);
        }

        Throw(burst, piece, cut.Middle);
      }
    }

    private void ThrowLumps(BurstOf burst)
    {
      var style = burst.Style;
      for (var i = 0; i < style.Lumps; i++)
      {
        var width = style.LumpSize * burst.Width * Mathf.Lerp(0.4f, 1.0f, GD.Randf());
        var size = style.LumpShape == LumpShape.Rough
          ? new Vector3(Mathf.Lerp(0.7f, 1.2f, GD.Randf()), Mathf.Lerp(0.6f, 1.0f, GD.Randf()), Mathf.Lerp(0.7f, 1.2f, GD.Randf())) * width
          : Vector3.One * width;

        var piece = GorePiece.Of(_lumps.Any(style.LumpShape), size, style, Lifetime());
        piece.ScaleLook(size);
        piece.Dress(style.LumpMaterial);
        piece.Paint(GoreStyle.Or(style.LumpColour, burst.Colour));
        if (style.Squash > 0.0f)
        {
          piece.Soften(style.Squash);
        }

        var from = new Vector3(GD.Randf() - 0.5f, GD.Randf() - 0.5f, GD.Randf() - 0.5f) * 0.7f;
        Throw(burst, piece, from * burst.Skin.Size);
      }
    }

    /// <param name="from">Where in the body it was, from the body's middle.</param>
    private void Throw(BurstOf burst, GorePiece piece, Vector3 from)
    {
      var style = burst.Style;
      var outward = from.LengthSquared() > 0.0001f ? from.Normalized() : Vector3.Up;
      var speed = outward * style.Burst + Vector3.Up * style.Lift + burst.Away * style.Push;

      piece.Position = burst.Skin.Centre + from;
      piece.LinearVelocity = speed * burst.Force * Mathf.Lerp(0.65f, 1.35f, GD.Randf());
      piece.AngularVelocity =
        new Vector3(GD.Randf() - 0.5f, GD.Randf() - 0.5f, GD.Randf() - 0.5f) * 2.0f * style.Spin;
      piece.TreeExited += () => _pieces.Remove(piece);
      if (style.DripSize > 0.0f)
      {
        piece.Landed += landed => Drip(burst, landed.GlobalPosition);
      }

      _pieces.Add(piece);
      AddChild(piece);

      var tooMany = _pieces.Count - MostPieces;
      for (var i = 0; i < tooMany; i++)
      {
        _pieces[i].Hurry();
      }
    }

    private void Drip(BurstOf burst, Vector3 at)
    {
      var width = burst.Style.DripSize * burst.Width * Mathf.Lerp(0.5f, 1.0f, GD.Randf());
      _stains.Spill(burst.Style.Masks, at, width, burst.Colour, StainSeconds, onGrass: false);
    }

    private void Spray(BurstOf burst)
    {
      if (burst.Style.Spray?.Instantiate() is not GpuParticles3D spray)
      {
        return;
      }

      var process = (ParticleProcessMaterial)spray.ProcessMaterial.Duplicate();
      process.EmissionBoxExtents = burst.Skin.Size * 0.3f;
      process.Color = burst.Colour;
      process.InitialVelocityMin *= burst.Force;
      process.InitialVelocityMax *= burst.Force;
      process.Direction = (Vector3.Up + burst.Away * 0.6f).Normalized();
      spray.ProcessMaterial = process;
      spray.Position = burst.Skin.Centre;
      spray.Finished += spray.QueueFree;
      AddChild(spray);
      spray.Emitting = true;
    }

    /// <summary>They must not all go in the same moment.</summary>
    private double Lifetime() => PieceSeconds * Mathf.Lerp(0.85f, 1.15f, GD.Randf());

    private bool IsNearCamera(Vector3 at) =>
      GetViewport().GetCamera3D() is { } camera && camera.GlobalPosition.DistanceTo(at) < ReachMetres;

    /// <summary>Null where the ground has no collider, which is only built around the player.</summary>
    private Vector3? GroundUnder(Vector3 at)
    {
      var query = PhysicsRayQueryParameters3D.Create(at + Vector3.Up * GroundAboveMetres, at + Vector3.Down * GroundBelowMetres);
      var hit = GetWorld3D().DirectSpaceState.IntersectRay(query);

      return hit.Count > 0 ? hit["position"].AsVector3() : null;
    }
  }
}
