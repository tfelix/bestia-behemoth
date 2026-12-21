using System.Collections.Generic;
using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Moves one of the player's own entities through waypoints; the server plans the way. No waypoints stops it.
  /// </summary>
  [Godot.GlobalClass]
  public partial class MoveEntityCMSG : ICMSG
  {
    [Export] public ulong EntityId { get; set; }

    [Export] public Godot.Collections.Array<Vector3> Waypoints { get; set; } = new Godot.Collections.Array<Vector3>();

    /// <summary>Adds the waypoints after the destination of the journey under way.</summary>
    [Export] public bool Append { get; set; }

    /// <summary>The tile steps this client already walks to the first waypoint; walked as sent when valid.</summary>
    [Export] public Godot.Collections.Array<Vector3> FirstLeg { get; set; } = new Godot.Collections.Array<Vector3>();

    /// <summary>What the journey is called on the map; the saved route's name when it follows one.</summary>
    [Export] public string Name { get; set; } = "";

    /// <summary>The notebook key of the saved route the waypoints come from, empty for none.</summary>
    [Export] public string RouteKey { get; set; } = "";

    /// <summary>Counts the player's clicks; the walk that answers one carries its number. 0 expects no answer.</summary>
    [Export] public int Click { get; set; }

    public override Envelope ToEnvelope()
    {
      var move = new global::Protocol.MoveEntity
      {
        EntityId = EntityId,
        Append = Append,
        Name = Name,
        RouteKey = RouteKey,
        Click = (uint)Click
      };

      foreach (var waypoint in Waypoints)
      {
        move.Waypoints.Add(Vec3Convert.ToProto(waypoint));
      }

      if (FirstLeg.Count > 0)
      {
        var steps = new List<global::Protocol.Vec3>();
        foreach (var step in FirstLeg)
        {
          steps.Add(Vec3Convert.ToProto(step));
        }

        move.FirstLeg = DeltaPathConvert.Encode(steps);
      }

      return new Envelope
      {
        MoveEntity = move
      };
    }
  }
}
