using System;
using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Which way the grass near the player is pushed over by the bodies in it, and how it springs back.
  /// </summary>
  /// <remarks>
  /// A torus of <see cref="ExtentMetres"/> that nobody scrolls: only ground within <see cref="RadiusMetres"/> of
  /// the centre is pressed, and a press is gone long before a walk could bring its alias into view. Godot-free, so
  /// the spring is testable; <see cref="GrassBendTexture"/> is what the shader reads.
  /// </remarks>
  public sealed class GrassBendField
  {
    public const int Size = 256;

    public const int TexelsPerMetre = 4;

    public const float ExtentMetres = (float)Size / TexelsPerMetre;

    /// <summary>How far from the centre grass is pressed. Past this a bent blade is too small to make out.</summary>
    public const float RadiusMetres = 26.0f;

    public const int BytesPerTexel = 2;

    /// <summary>The byte an upright blade is stored as, so that a lean either way fits beside it.</summary>
    public const byte Upright = 128;

    /// <summary>A centre that jumps this far is a teleport, and what was pressed there stays behind.</summary>
    private const float TeleportMetres = 16.0f;

    /// <summary>Seconds a blade takes to give way to a body.</summary>
    private const float GiveWaySeconds = 0.05f;

    /// <summary>The spring a released blade swings back on: slow enough to leave a wake, and it overshoots once.</summary>
    private const float SpringRate = 2.8f;

    private const float SpringDamping = 0.5f;

    /// <summary>How much of the push goes along the walk rather than out to the sides.</summary>
    private const float ForwardShare = 0.7f;

    /// <summary>The share of the radius under full push, before it falls off to the rim.</summary>
    private const float CoreShare = 0.45f;

    private const float LongestStepSeconds = 0.05f;

    private const float SettledSquared = 0.0004f;

    private readonly Vector2[] _bend = new Vector2[Size * Size];
    private readonly Vector2[] _swing = new Vector2[Size * Size];
    private readonly Vector2[] _push = new Vector2[Size * Size];
    private readonly bool[] _isMoving = new bool[Size * Size];

    private readonly List<int> _moving = new();

    private Vector2? _centre;

    public GrassBendField()
    {
      Array.Fill(Bytes, Upright);
    }

    /// <summary>The field as the texture holds it: the lean along x and z, <see cref="Upright"/> for none.</summary>
    public byte[] Bytes { get; } = new byte[Size * Size * BytesPerTexel];

    public Vector2 Centre => _centre ?? Vector2.Zero;

    public bool IsStill => _moving.Count == 0;

    public void MoveTo(Vector2 centre)
    {
      if (_centre.HasValue && _centre.Value.DistanceTo(centre) > TeleportMetres)
      {
        Clear();
      }

      _centre = centre;
    }

    /// <summary>The lean at a point: its direction on the ground, and 1 for a blade pushed all the way over.</summary>
    public Vector2 BendAt(Vector2 at) => _bend[TexelAt(TexelOf(at.X), TexelOf(at.Y))];

    /// <summary>
    /// Pushes the grass aside for a body that moved from one point to another since the last <see cref="Step"/>.
    /// </summary>
    public void Press(Vector2 from, Vector2 to, float radius)
    {
      if (!_centre.HasValue || radius <= 0.0f || _centre.Value.DistanceTo(to) > RadiusMetres)
      {
        return;
      }

      var walked = to - from;
      if (walked.Length() > TeleportMetres)
      {
        walked = Vector2.Zero;
        from = to;
      }

      var forward = walked.Normalized() * ForwardShare;

      var firstX = TexelOf(Mathf.Min(from.X, to.X) - radius);
      var lastX = TexelOf(Mathf.Max(from.X, to.X) + radius);
      var firstY = TexelOf(Mathf.Min(from.Y, to.Y) - radius);
      var lastY = TexelOf(Mathf.Max(from.Y, to.Y) + radius);

      for (var y = firstY; y <= lastY; y++)
      {
        for (var x = firstX; x <= lastX; x++)
        {
          var at = new Vector2(x + 0.5f, y + 0.5f) / TexelsPerMetre;
          var away = at - Closest(from, walked, at);
          var share = away.Length() / radius;

          if (share < 1.0f)
          {
            PushTexel(TexelAt(x, y), away / radius + forward, 1.0f - Mathf.SmoothStep(CoreShare, 1.0f, share));
          }
        }
      }
    }

    /// <summary>Moves every pressed blade on, and lets go of the ones nothing pressed since the last call.</summary>
    public void Step(float seconds)
    {
      seconds = Mathf.Min(seconds, LongestStepSeconds);
      var givesWay = 1.0f - Mathf.Exp(-seconds / GiveWaySeconds);

      for (var i = _moving.Count - 1; i >= 0; i--)
      {
        var at = _moving[i];

        // Only a push harder than the lean counts, or the weak rim of a body walking off would stand its wake up.
        if (_push[at].LengthSquared() > _bend[at].LengthSquared())
        {
          _bend[at] += (_push[at] - _bend[at]) * givesWay;
          _swing[at] = Vector2.Zero;
        }
        else
        {
          var pull = -SpringRate * SpringRate * _bend[at] - 2.0f * SpringDamping * SpringRate * _swing[at];
          _swing[at] += pull * seconds;
          _bend[at] += _swing[at] * seconds;

          if (_bend[at].LengthSquared() + _swing[at].LengthSquared() < SettledSquared)
          {
            _bend[at] = Vector2.Zero;
            _swing[at] = Vector2.Zero;
            _isMoving[at] = false;
            _moving[i] = _moving[^1];
            _moving.RemoveAt(_moving.Count - 1);
          }
        }

        _push[at] = Vector2.Zero;

        Bytes[at * BytesPerTexel] = Encode(_bend[at].X);
        Bytes[at * BytesPerTexel + 1] = Encode(_bend[at].Y);
      }
    }

    private void Clear()
    {
      Array.Clear(_bend);
      Array.Clear(_swing);
      Array.Clear(_push);
      Array.Clear(_isMoving);
      Array.Fill(Bytes, Upright);
      _moving.Clear();
    }

    /// <summary>The harder of two pushes wins, so two bodies side by side do not cancel out between them.</summary>
    private void PushTexel(int at, Vector2 direction, float strength)
    {
      if (direction.IsZeroApprox() || strength * strength <= _push[at].LengthSquared())
      {
        return;
      }

      _push[at] = direction.Normalized() * strength;

      if (!_isMoving[at])
      {
        _isMoving[at] = true;
        _moving.Add(at);
      }
    }

    private static Vector2 Closest(Vector2 from, Vector2 walked, Vector2 at)
    {
      var length = walked.LengthSquared();

      return length <= 0.0f ? from : from + walked * Mathf.Clamp((at - from).Dot(walked) / length, 0.0f, 1.0f);
    }

    private static byte Encode(float lean) =>
      (byte)(Upright + Mathf.RoundToInt(Mathf.Clamp(lean, -1.0f, 1.0f) * (byte.MaxValue - Upright)));

    private static int TexelOf(float metres) => Mathf.FloorToInt(metres * TexelsPerMetre);

    private static int TexelAt(int x, int y) => Mathf.PosMod(y, Size) * Size + Mathf.PosMod(x, Size);
  }
}
