using BestiaBehemothClient.Game.World;
using Godot;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class GrassBendFieldTest
  {
    private const float Frame = 1.0f / 60.0f;

    /// <summary>Past the origin and past a multiple of the extent, where a slip in the wrapping would show.</summary>
    private static readonly Vector2 Here = new(-1000.0f, 70000.0f);

    private static readonly Vector2 East = new(0.5f, 0.0f);

    private static GrassBendField FieldAt(Vector2 centre)
    {
      var field = new GrassBendField();
      field.MoveTo(centre);

      return field;
    }

    private static void Hold(GrassBendField field, Vector2 at, int frames)
    {
      for (var frame = 0; frame < frames; frame++)
      {
        field.Press(at, at, 1.0f);
        field.Step(Frame);
      }
    }

    private static void Release(GrassBendField field, float seconds)
    {
      for (var time = 0.0f; time < seconds; time += Frame)
      {
        field.Step(Frame);
      }
    }

    [Fact]
    public void GrassLeansAwayFromABodyStandingInIt()
    {
      var field = FieldAt(Here);

      Hold(field, Here, 30);

      Assert.True(field.BendAt(Here + East).X > 0.5f);
      Assert.True(field.BendAt(Here - East).X < -0.5f);
      Assert.Equal(Vector2.Zero, field.BendAt(Here + 3.0f * East));
    }

    [Fact]
    public void AWalkPushesTheGrassUnderItForward()
    {
      var field = FieldAt(Here);

      field.Press(Here - East, Here + East, 1.0f);
      field.Step(Frame);

      Assert.True(field.BendAt(Here).X > 0.0f);
    }

    [Fact]
    public void AWalkLeavesAWakeLeaningTheWayItWent()
    {
      const float metresPerSecond = 5.0f;
      var field = FieldAt(Here);
      var at = Here - 6.0f * East;

      while (at.X < Here.X + 2.0f)
      {
        var next = at + new Vector2(metresPerSecond * Frame, 0.0f);
        field.Press(at, next, 0.85f);
        field.Step(Frame);
        at = next;
      }

      Assert.True(field.BendAt(Here + East).X > 0.6f);
      Assert.True(field.BendAt(Here - East).X > 0.2f);
    }

    /// <summary>At 20 frames a second a runner covers a quarter metre a frame; a fast mount covers several.</summary>
    [Fact]
    public void AFastBodyLeavesNoGapBetweenTwoFrames()
    {
      var field = FieldAt(Here);

      field.Press(Here, Here + 10.0f * East, 0.5f);
      field.Step(Frame);

      for (var metres = 0.0f; metres <= 5.0f; metres += 0.25f)
      {
        Assert.NotEqual(Vector2.Zero, field.BendAt(Here + new Vector2(metres, 0.0f)));
      }
    }

    [Fact]
    public void ReleasedGrassSwingsPastUprightAndThenStandsStill()
    {
      var field = FieldAt(Here);
      Hold(field, Here, 30);

      var furthestBack = 0.0f;
      for (var frame = 0; frame < 120; frame++)
      {
        field.Step(Frame);
        furthestBack = Mathf.Min(furthestBack, field.BendAt(Here + East).X);
      }

      Assert.InRange(furthestBack, -0.5f, -0.05f);

      Release(field, 4.0f);

      Assert.True(field.IsStill);
      Assert.Equal(Vector2.Zero, field.BendAt(Here + East));
      Assert.All(field.Bytes, stored => Assert.Equal(GrassBendField.Upright, stored));
    }

    [Fact]
    public void ABodyOutsideTheWindowMovesNothing()
    {
      var field = FieldAt(Here);
      var faraway = Here + new Vector2(GrassBendField.RadiusMetres + 1.0f, 0.0f);

      field.Press(faraway, faraway, 1.0f);

      Assert.True(field.IsStill);
    }

    [Fact]
    public void ATeleportLeavesThePressedGrassBehind()
    {
      var field = FieldAt(Here);
      Hold(field, Here, 30);

      field.MoveTo(Here + new Vector2(GrassBendField.ExtentMetres, 0.0f));

      Assert.True(field.IsStill);
      Assert.All(field.Bytes, stored => Assert.Equal(GrassBendField.Upright, stored));
    }

    [Fact]
    public void ALongFrameDoesNotThrowTheSpring()
    {
      var field = FieldAt(Here);
      Hold(field, Here, 30);

      for (var frame = 0; frame < 20; frame++)
      {
        field.Step(2.0f);
        Assert.True(field.BendAt(Here + East).Length() <= 1.0f);
      }
    }
  }
}
