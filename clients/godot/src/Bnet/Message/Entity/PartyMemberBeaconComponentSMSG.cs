using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Where a party member's master or bestia stands. Heard by the other party members being played, wherever
  /// they stand, so it arrives for entities that have no node here; see <c>EntityManager.get_party_beacons</c>.
  /// </summary>
  [GlobalClass]
  public partial class PartyMemberBeaconComponentSMSG : EntitySMSG
  {
    /// <summary>In Godot's axes like every other client position.</summary>
    [Export] public Vector3 Position { get; set; }

    /// <summary>The master the entity belongs to, so the beacon can be dropped once it leaves the party.</summary>
    [Export] public ulong MasterId { get; set; }

    public static PartyMemberBeaconComponentSMSG FromProto(ulong entityId, global::Protocol.PartyMemberBeaconSMSG proto)
    {
      var message = new PartyMemberBeaconComponentSMSG
      {
        EntityId = entityId,
        MasterId = proto.MasterId
      };

      // Server z-up to Godot y-up.
      if (proto.Position != null)
      {
        message.Position = new Vector3(proto.Position.X, proto.Position.Z, proto.Position.Y);
      }

      return message;
    }

    public override string ToString()
    {
      return $"PartyMemberBeaconComponentSMSG(EntityId={EntityId}, MasterId={MasterId}, Position={Position})";
    }
  }
}
