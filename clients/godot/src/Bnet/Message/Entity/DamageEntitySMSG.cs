using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// How a damage tag should read. Mirrored in GDScript by
  /// Game/Entity/Visual/DamageTag/damage_type.gd, since an exported C# enum reaches GDScript as a
  /// plain int. Ordinals match <c>protocol.DamageType</c>.
  /// </summary>
  public enum DamageType
  {
    Miss = 0,
    Normal = 1,
    Crit = 2,
    Dodge = 3,
    Heal = 4,
    Block = 5
  }

  /// <summary>
  /// Message to send damage information to the server.
  /// </summary>
  [GlobalClass]
  public partial class DamageEntitySMSG : EntitySMSG
  {
    [Export] public ulong SourceEntityId { get; set; }
    [Export] public int AttackId { get; set; }
    [Export] public uint Damage { get; set; }
    [Export] public uint Div { get; set; }
    [Export] public uint SkillLevel { get; set; }
    [Export] public DamageType Type { get; set; }

    /// <summary>The ammo item a shot spent, drawn flying from the source; 0 for anything not shot.</summary>
    [Export] public uint ProjectileItemId { get; set; }

    public DamageEntitySMSG()
    {
    }

    /// <summary>
    /// Static factory method to create DamageEntityCMSG from protobuf message
    /// </summary>
    /// <param name="protoDamageEntity">The protobuf DamageEntitySMSG message from the server</param>
    /// <returns>A new DamageEntityCMSG instance</returns>
    public static DamageEntitySMSG FromProto(global::Protocol.DamageEntitySMSG protoDamageEntity)
    {
      return new DamageEntitySMSG()
      {
        EntityId = protoDamageEntity.EntityId,
        SourceEntityId = protoDamageEntity.SourceEntityId,
        AttackId = protoDamageEntity.AttackId,
        Damage = protoDamageEntity.Damage,
        Div = protoDamageEntity.Div,
        SkillLevel = protoDamageEntity.SkillLevel,
        Type = MapDamageTypeFromProto(protoDamageEntity.Type),
        ProjectileItemId = protoDamageEntity.ProjectileItemId
      };
    }

    /// <summary>
    /// Maps protobuf DamageType to local DamageType enum
    /// </summary>
    /// <param name="protoDamageType">The protobuf damage type</param>
    /// <returns>The local damage type</returns>
    private static DamageType MapDamageTypeFromProto(global::Protocol.DamageType protoDamageType)
    {
      return protoDamageType switch
      {
        global::Protocol.DamageType.Miss => DamageType.Miss,
        global::Protocol.DamageType.Normal => DamageType.Normal,
        global::Protocol.DamageType.Crit => DamageType.Crit,
        global::Protocol.DamageType.Dodge => DamageType.Dodge,
        global::Protocol.DamageType.Heal => DamageType.Heal,
        global::Protocol.DamageType.Block => DamageType.Block,
        // An unmapped future value is an ordinary hit, not a miss: Miss now renders as the word
        // "Miss", and claiming the attack missed is worse than showing its number.
        _ => DamageType.Normal
      };
    }

    public override string ToString()
    {
      return $"DamageEntityCMSG(EntityId={EntityId}, SourceEntityId={SourceEntityId}, AttackId={AttackId}, Damage={Damage}, Div={Div}, SkillLevel={SkillLevel}, Type={Type})";
    }
  }
}
