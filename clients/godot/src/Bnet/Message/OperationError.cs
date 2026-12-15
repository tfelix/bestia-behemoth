using System.Linq;
using Godot;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// Godot-friendly wrapper for OperationError protobuf data
  /// </summary>
  [GlobalClass]
  public partial class OperationError : ISMSG
  {
    [Export]
    public int Code { get; set; }

    /// <summary>
    /// <see cref="Code"/> as its lowercase snake_case enum name, for the GDScript side. GDScript cannot see
    /// a C# enum's members, so matching on this is what keeps a new denial reason from being re-declared as
    /// a bare ordinal over there - the duplication <c>create_new_master.gd</c> still shows. The chat window
    /// turns it straight into an <c>ERROR_*</c> translation key, so the spelling <see cref="EnumName"/>
    /// produces is the one <c>general.csv</c> has to use.
    /// </summary>
    [Export]
    public string CodeName { get; set; } = string.Empty;

    /// <summary>
    /// Substitution values for the message template the client holds for <see cref="CodeName"/>, in order -
    /// a player's name, a count, a place. The server sends values and never a finished sentence, so the
    /// wording and its translation stay here. Empty for most codes.
    /// </summary>
    [Export]
    public string[] Args { get; set; } = [];

    /// <summary>
    /// Creates an OperationError message from protobuf data
    /// </summary>
    /// <param name="protoOperationError">The protobuf OperationError object</param>
    /// <returns>Godot-friendly OperationError object</returns>
    public static OperationError FromProto(global::Protocol.OperationError protoOperationError)
    {
      return new OperationError
      {
        Code = (int)protoOperationError.Code,
        CodeName = EnumName.Of(protoOperationError.Code),
        Args = protoOperationError.Args.ToArray()
      };
    }

    /// <summary>
    /// Converts this OperationError back to protobuf format
    /// </summary>
    /// <returns>Protobuf OperationError object</returns>
    public global::Protocol.OperationError ToProto()
    {
      var proto = new global::Protocol.OperationError
      {
        Code = (global::Protocol.OpError)Code
      };
      proto.Args.AddRange(Args);

      return proto;
    }

    /// <summary>
    /// Gets the error code as the original enum type for C# usage
    /// </summary>
    public global::Protocol.OpError ErrorCode => (global::Protocol.OpError)Code;

    /// <summary>
    /// Checks if the error is related to master name already being taken
    /// </summary>
    public bool IsMasterNameAlreadyTaken => ErrorCode == global::Protocol.OpError.MasterNameAlreadyTaken;

    /// <summary>
    /// Checks if the error is related to maximum masters limit reached
    /// </summary>
    public bool IsMasterMaxReached => ErrorCode == global::Protocol.OpError.MasterMaxMastersReached;

    /// <summary>
    /// Checks if the error is related to invalid master name
    /// </summary>
    public bool IsMasterInvalidName => ErrorCode == global::Protocol.OpError.MasterInvalidName;

    /// <summary>
    /// Checks if the error is a general master error
    /// </summary>
    public bool IsMasterGeneralError => ErrorCode == global::Protocol.OpError.MasterGeneralError;
  }
}