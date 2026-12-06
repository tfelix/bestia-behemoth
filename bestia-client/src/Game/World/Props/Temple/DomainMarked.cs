using Godot;

namespace BestiaBehemothClient.Game.World.Props.Temple
{
  /// <summary>A temple prop that wears its god's domain colour on one part, chosen by the server's variant.</summary>
  public partial class DomainMarked : Node3D, IVariantProp
  {
    [Export]
    public MeshInstance3D Mark { get; set; }

    public void ShowVariant(int variant)
    {
      Mark.MaterialOverride = DomainColours.MaterialOf(variant);
    }
  }
}
