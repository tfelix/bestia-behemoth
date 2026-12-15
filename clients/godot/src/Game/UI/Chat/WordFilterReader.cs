using Godot;

namespace BestiaBehemothClient.Game.UI.Chat
{
  /// <summary>Hands <see cref="WordFilter.Standard"/> to GDScript, which cannot call a static C# member.</summary>
  [GlobalClass]
  public partial class WordFilterReader : RefCounted
  {
    public string Mask(string text)
    {
      return WordFilter.Standard.Mask(text);
    }

    public bool AllowsName(string name)
    {
      return WordFilter.Standard.AllowsName(name);
    }
  }
}
