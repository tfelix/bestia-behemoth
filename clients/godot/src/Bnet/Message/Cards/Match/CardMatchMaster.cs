using System.Linq;
using Godot;
using View = Protocol.CardMatchViewSMSG.Types;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>What both masters know about one master.</summary>
  [GlobalClass]
  public partial class CardMatchMaster : GodotObject
  {
    [Export] public string Name { get; set; } = "";
    [Export] public int Health { get; set; }

    /// <summary>Mana by element name, such as "fire".</summary>
    [Export] public Godot.Collections.Dictionary<string, int> Mana { get; set; } = [];

    [Export] public int DeckSize { get; set; }
    [Export] public int HandSize { get; set; }

    /// <summary>Rules ids, the oldest first.</summary>
    [Export] public Godot.Collections.Array<int> Grave { get; set; } = [];

    [Export] public Godot.Collections.Array<int> Banished { get; set; } = [];
    [Export] public bool WellspringPlayed { get; set; }

    public static CardMatchMaster FromProto(View.Master proto)
    {
      var master = new CardMatchMaster
      {
        Name = proto.Name,
        Health = proto.Health,
        DeckSize = (int)proto.DeckSize,
        HandSize = (int)proto.HandSize,
        Grave = new(proto.Grave.Select(id => (int)id)),
        Banished = new(proto.Banished.Select(id => (int)id)),
        WellspringPlayed = proto.WellspringPlayed,
      };
      foreach (var mana in proto.Mana)
      {
        master.Mana[EnumName.Of(mana.Element)] = (int)mana.Amount;
      }

      return master;
    }
  }
}
