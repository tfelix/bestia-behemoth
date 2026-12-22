using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>Everything a body's material reads at one corner of a triangle.</summary>
  public readonly record struct BodyVertex(
    Vector3 Position, Vector3 Normal, Vector4 Tangent, Color Colour, Vector2 Uv, Vector2 Uv2)
  {
    public BodyVertex Towards(BodyVertex other, float share)
    {
      // The tangent's sign says which way the texture is mirrored, so it is taken over and not mixed.
      var tangent = Tangent.Lerp(other.Tangent, share);
      tangent.W = Tangent.W;

      return new BodyVertex(
        Position.Lerp(other.Position, share), Normal.Lerp(other.Normal, share).Normalized(), tangent,
        Colour.Lerp(other.Colour, share), Uv.Lerp(other.Uv, share), Uv2.Lerp(other.Uv2, share));
    }
  }
}
