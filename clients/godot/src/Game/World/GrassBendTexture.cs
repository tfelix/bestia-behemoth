using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Publishes a <see cref="GrassBendField"/> to every material drawn with <c>grass.gdshaderinc</c>.
  /// </summary>
  /// <remarks>
  /// Shader globals, as the wind is: the field, the herbs and the reeds are pushed over by the same bodies.
  /// </remarks>
  public sealed class GrassBendTexture
  {
    private static readonly StringName TextureParameter = "grass_bend";
    private static readonly StringName WindowParameter = "grass_bend_window";

    private readonly ImageTexture _texture;
    private bool _isDrawnStill = true;

    public GrassBendTexture()
    {
      _texture = ImageTexture.CreateFromImage(Pixels());
      RenderingServer.GlobalShaderParameterSet(TextureParameter, _texture);
    }

    public GrassBendField Field { get; } = new();

    public void Publish()
    {
      if (!Field.IsStill || !_isDrawnStill)
      {
        _texture.Update(Pixels());
        _isDrawnStill = Field.IsStill;
      }

      RenderingServer.GlobalShaderParameterSet(WindowParameter, new Vector4(
        Field.Centre.X, Field.Centre.Y, GrassBendField.RadiusMetres, GrassBendField.ExtentMetres));
    }

    /// <summary>Stands all grass up again, for a world that is being left.</summary>
    public static void Unpublish() => RenderingServer.GlobalShaderParameterSet(WindowParameter, Vector4.Zero);

    private Image Pixels() =>
      Image.CreateFromData(GrassBendField.Size, GrassBendField.Size, false, Image.Format.Rg8, Field.Bytes);
  }
}
