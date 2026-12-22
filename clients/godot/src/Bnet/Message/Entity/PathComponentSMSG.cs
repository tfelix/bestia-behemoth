using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// The waypoints an entity is walking, as Vector3 positions in Godot's axis order.
  /// <para>
  /// Sent once per walk, not per tile step - the client follows the waypoints itself with the same
  /// arithmetic the server's MoveSystem uses (see Entity's movement prediction header).
  /// </para>
  /// <para>
  /// An empty <see cref="Path"/> is the stop notification, and then <see cref="StopPosition"/> says
  /// where the entity actually halted. Guard on <see cref="HasStopPosition"/>: it is absent for an
  /// entity the server has no position for.
  /// </para>
  /// </summary>
  [GlobalClass]
  public partial class PathComponentSMSG : EntitySMSG
  {
    [Export]
    public Godot.Collections.Array<Vector3> Path { get; set; } = new Godot.Collections.Array<Vector3>();

    /// <summary>Where the entity stopped; only meaningful when <see cref="HasStopPosition"/> is true.</summary>
    [Export]
    public Vector3 StopPosition { get; set; } = Vector3.Zero;

    /// <summary>Whether the server told us where the entity stopped, as opposed to leaving it to our prediction.</summary>
    [Export]
    public bool HasStopPosition { get; set; }

    /// <summary>
    /// How far the entity already is along the first segment, 0..1. Zero for a walk that is just starting;
    /// non-zero when we are being told about one already under way.
    /// </summary>
    [Export]
    public float StartOffset { get; set; }

    /// <summary>The newest click of the player's own this walk answers, 0 for one nobody clicked.</summary>
    [Export]
    public int Click { get; set; }

    public static PathComponentSMSG FromProto(ulong entityId, global::Protocol.PathComponentSMSG protoPath)
    {
      var pathComponent = new PathComponentSMSG
      {
        EntityId = entityId,
        Path = new Godot.Collections.Array<Vector3>(),
        HasStopPosition = protoPath.StopPosition != null,
        StartOffset = protoPath.StartOffset,
        Click = (int)protoPath.Click
      };

      foreach (var pathPoint in DeltaPathConvert.Decode(protoPath.Path))
      {
        pathComponent.Path.Add(ToGodot(pathPoint));
      }

      if (protoPath.StopPosition != null)
      {
        pathComponent.StopPosition = ToGodot(protoPath.StopPosition);
      }

      return pathComponent;
    }

    private static Vector3 ToGodot(global::Protocol.Vec3 vec) => new Vector3(vec.X, vec.Z, vec.Y);
  }
}
