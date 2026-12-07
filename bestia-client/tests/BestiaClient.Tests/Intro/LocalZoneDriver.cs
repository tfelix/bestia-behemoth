using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Intro;
using Bnet;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>Plays the client's side of a session against a <see cref="LocalZone"/> and records the replies.</summary>
  internal sealed class LocalZoneDriver
  {
    internal static readonly IntroMap Map = IntroMap.Build();

    internal LocalZone Zone { get; }
    internal List<Envelope> Replies { get; } = new();

    internal LocalZoneDriver()
    {
      Zone = new LocalZone(Map);
      Zone.Start(Replies.Add);
    }

    /// <summary>Authentication, master select and get self, as the client sends them on its way into the world.</summary>
    internal LocalZoneDriver EnterWorld()
    {
      Send(new Envelope { Authentication = new Authentication() });
      Send(new Envelope { SelectMaster = new SelectMasterCMSG { MasterId = IntroMaster.MasterId } });
      Send(new Envelope { GetSelf = new GetSelfCMSG() });
      return this;
    }

    /// <summary>Asks for every chunk the manifest announced, as <c>ChunkStreamManager</c> does.</summary>
    internal LocalZoneDriver RequestAnnouncedChunks()
    {
      var request = new ChunkRequestCMSG();
      request.Chunks.Add(Replies.Where(r => r.ChunkManifest != null).SelectMany(r => r.ChunkManifest.Added).Select(a => a.Pos));
      Send(new Envelope { ChunkRequest = request });
      return this;
    }

    internal void Send(Envelope envelope) => Zone.Receive(envelope);

    internal IEnumerable<Envelope.MessageOneofCase> ReplyCases => Replies.Select(r => r.MessageCase);

    internal int IndexOf(System.Func<Envelope, bool> match) => Replies.FindIndex(r => match(r));
  }
}
