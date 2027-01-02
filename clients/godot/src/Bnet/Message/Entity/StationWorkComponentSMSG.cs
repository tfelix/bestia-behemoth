using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>An entity is busy with the queue of a crafting station, until <see cref="Removed"/>.</summary>
  [GlobalClass]
  public partial class StationWorkComponentSMSG : EntitySMSG
  {
    /// <summary>As <see cref="CastingComponentSMSG.Work"/>.</summary>
    [Export] public string Work { get; set; } = "";

    /// <summary>The tile the station stands on.</summary>
    [Export] public Vector3 Station { get; set; }

    [Export] public bool Removed { get; set; }

    public static StationWorkComponentSMSG FromProto(ulong entityId, global::Protocol.StationWorkComponentSMSG proto)
    {
      return new StationWorkComponentSMSG
      {
        EntityId = entityId,
        Work = CastingComponentSMSG.NameOf(proto.Work),
        // Server z-up to Godot y-up.
        Station = new Vector3(proto.Station.X, proto.Station.Z, proto.Station.Y),
        Removed = proto.Removed
      };
    }

    public override string ToString()
    {
      return $"StationWorkComponentSMSG(EntityId={EntityId}, Work={Work}, Station={Station}, Removed={Removed})";
    }
  }
}
