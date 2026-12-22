using System;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>
  /// One thing that flew off a body. It falls, comes to rest, and dissolves when its time is up.
  /// </summary>
  public sealed partial class GorePiece : RigidBody3D
  {
    private const float DissolveSeconds = 1.4f;
    private const float SquashSeconds = 0.22f;

    /// <summary>Real gravity looks slow on things this small.</summary>
    private const float Weight = 1.6f;

    private static readonly StringName Tint = "fx_tint";
    private static readonly StringName Inside = "fx_inside";
    private static readonly StringName Dissolve = "fx_dissolve";
    private static readonly StringName DissolveOrigin = "fx_origin";
    private static readonly StringName DissolveExtent = "fx_extent";
    private static readonly StringName EyeCell = "eye_cell";

    private MeshInstance3D _look;
    private float _extent;
    private float _squash;
    private double _secondsLeft;
    private bool _hasLanded;

    /// <summary>It touched the ground for the first time.</summary>
    public event Action<GorePiece> Landed;

    /// <param name="mesh">Around its own middle.</param>
    /// <param name="size">The room it takes, in metres.</param>
    public static GorePiece Of(Mesh mesh, Vector3 size, GoreStyle style, double seconds)
    {
      var piece = new GorePiece
      {
        // Nothing else in the world bumps into it, and no click lands on it.
        CollisionLayer = 0,
        CollisionMask = 1,
        ContactMonitor = true,
        MaxContactsReported = 1,
        GravityScale = Weight,
        PhysicsMaterialOverride = new PhysicsMaterial { Bounce = style.Bounce, Friction = style.Friction },
        _look = new MeshInstance3D { Mesh = mesh },
        _extent = size.Length(),
        _secondsLeft = seconds
      };

      // A box, however crumpled the piece is: a hull of its mesh costs far more in the solver.
      var box = new BoxShape3D { Size = (size * 0.8f).Max(Vector3.One * 0.05f) };
      piece.AddChild(new CollisionShape3D { Shape = box });
      piece.AddChild(piece._look);

      return piece;
    }

    /// <summary>Makes it a soft lump. It then keeps upright, because it has to know which way is flat.</summary>
    public void Soften(float squash)
    {
      _squash = squash;
      LockRotation = true;
    }

    public void ScaleLook(Vector3 scale) => _look.Scale = scale;

    public void Dress(Material material) => _look.MaterialOverride = material;

    public void Paint(Color tint) => _look.SetInstanceShaderParameter(Tint, tint);

    public void PaintInside(Color inside) => _look.SetInstanceShaderParameter(Inside, inside);

    public void ShowEyes(Variant cell) => _look.SetInstanceShaderParameter(EyeCell, cell);

    /// <summary>Has it dissolve now, to make room for others.</summary>
    public void Hurry() => _secondsLeft = Math.Min(_secondsLeft, DissolveSeconds);

    public override void _Ready()
    {
      BodyEntered += OnBodyEntered;
    }

    public override void _Process(double delta)
    {
      _secondsLeft -= delta;
      if (_secondsLeft <= 0.0)
      {
        QueueFree();
        return;
      }

      // Asleep it stays where it is, and the physics server need not ask again.
      if (_hasLanded && Sleeping && !Freeze)
      {
        Freeze = true;
      }

      if (_secondsLeft < DissolveSeconds)
      {
        _look.SetInstanceShaderParameter(DissolveOrigin, GlobalPosition);
        _look.SetInstanceShaderParameter(DissolveExtent, _extent);
        _look.SetInstanceShaderParameter(Dissolve, 1.0f - (float)(_secondsLeft / DissolveSeconds));
      }
    }

    private void OnBodyEntered(Node body)
    {
      if (_hasLanded)
      {
        return;
      }

      _hasLanded = true;
      Landed?.Invoke(this);
      if (_squash > 0.0f)
      {
        Flatten();
      }
    }

    private void Flatten()
    {
      var rest = _look.Scale;
      var flat = rest * new Vector3(1.0f + _squash * 0.5f, 1.0f - _squash, 1.0f + _squash * 0.5f);
      // It sinks as well, or a flat lump would hover on its box.
      var sunk = Vector3.Down * _look.GetAabb().Size.Y * 0.5f * rest.Y * _squash;

      var tween = CreateTween().SetParallel();
      tween.TweenProperty(_look, "scale", flat, SquashSeconds).SetTrans(Tween.TransitionType.Back).SetEase(Tween.EaseType.Out);
      tween.TweenProperty(_look, "position", sunk, SquashSeconds);
    }
  }
}
