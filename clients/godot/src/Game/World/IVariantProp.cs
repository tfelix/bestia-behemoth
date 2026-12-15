namespace BestiaBehemothClient.Game.World
{
  /// <summary>A prop scene whose look depends on the server's variant beyond which scene is picked.</summary>
  public interface IVariantProp
  {
    void ShowVariant(int variant);
  }
}
