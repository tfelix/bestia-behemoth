using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Intro;
using Protocol;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>Plays the client's side of a session against a <see cref="LocalZone"/> and records the replies.</summary>
  internal sealed class LocalZoneDriver
  {
    internal static readonly IntroMap Map = IntroMap.Build(ShippedPrefabs.Catalogue);

    internal LocalZone Zone { get; }
    internal List<Envelope> Replies { get; } = new();
    internal List<string> Cues { get; } = new();
    internal List<IntroCue> CuesOnTiles { get; } = new();

    internal LocalZoneDriver()
    {
      Zone = new LocalZone(Map.Fork(), cue =>
      {
        Cues.Add(cue.Name);
        CuesOnTiles.Add(cue);
      });
      Zone.Start(Replies.Add);
    }

    /// <summary>Runs the zone for <paramref name="seconds"/> in server ticks.</summary>
    internal void Run(double seconds)
    {
      for (var elapsed = 0.0; elapsed < seconds; elapsed += 0.05)
      {
        Zone.Tick(0.05);
      }
    }

    /// <summary>The text keys of the thoughts and lines the master was shown, in order.</summary>
    internal IEnumerable<string> SpokenKeys => Replies.Where(r => r.Conversation != null).Select(r => r.Conversation.Speech.Key);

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

    /// <summary>The intro scene reports the opening played, which wakes the master and lets them walk.</summary>
    internal LocalZoneDriver WakeUp()
    {
      Zone.OpeningPlayed();
      return this;
    }

    /// <summary>Empties the chest into the bag, then picks up the apple and eats it: what opens the house's door.</summary>
    internal LocalZoneDriver EmptyTheChestAndEatTheApple()
    {
      Send(new Envelope { InteractEntity = new InteractEntityCMSG { EntityId = IntroHouse.ChestId } });
      foreach (var item in new[] { IntroBags.StoneHatchet, IntroBags.NoviceDress })
      {
        Send(new Envelope
        {
          TransferItem = new TransferItemCMSG
          {
            FromEntityId = IntroHouse.ChestId, ToEntityId = IntroMaster.EntityId, PlayerItemId = item.PlayerItemId,
            Amount = 1
          }
        });
      }

      Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroHouse.AppleEntityId } });
      Send(new Envelope { UseItem = new UseItemCMSG { PlayerItemId = IntroBags.Apple.PlayerItemId } });
      return this;
    }

    /// <summary>Talks to Dörthe and answers her until she asks for firewood, which opens the way out of the home.</summary>
    internal LocalZoneDriver AgreeToFetchWoodForDoerthe()
    {
      Send(new Envelope { InteractEntity = new InteractEntityCMSG { EntityId = IntroDoerthe.EntityId } });
      foreach (var topic in new[] { IntroDoerthe.RatsTopic, IntroDoerthe.DreamTopic, IntroDoerthe.WoodTopic })
      {
        Answer(topic);
      }

      return this;
    }

    /// <summary>With the hatchet in hand, fells the hint tree and picks up two of its logs: the firewood.</summary>
    internal LocalZoneDriver GatherTheFirewood()
    {
      EmptyTheChestAndEatTheApple();
      Send(new Envelope
      {
        EquipItem = new EquipItemCMSG { PlayerItemId = IntroBags.StoneHatchet.PlayerItemId, Slot = IntroBags.RightHandSlot }
      });
      Send(new Envelope { AttackEntity = new AttackEntityCMSG { EntityId = Map.HintTreeId } });
      Run(4.0);

      foreach (var log in new[] { LocalZone.FirstLogEntityId, LocalZone.FirstLogEntityId + 1 })
      {
        Send(new Envelope { LootItem = new LootItemCMSG { EntityId = log } });
      }

      return this;
    }

    /// <summary>
    /// Plays the story up to the fight: Dörthe's wood, the firewood, her note, the walk through the arena to the ring,
    /// and the question for her that the Herald answers with the fight.
    /// </summary>
    internal LocalZoneDriver AskTheHeraldForDoerthe()
    {
      AgreeToFetchWoodForDoerthe();
      GatherTheFirewood();
      Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroDoerthe.NoteEntityId } });
      WalkTo(IntroLayout.NorthPath.CentreX, IntroLayout.Arena.Bottom - 10, seconds: 40);
      WalkTo(IntroLayout.CircleCentreX, IntroLayout.CircleCentreY, seconds: 12);
      Run(IntroStory.RiftToHeraldSeconds + IntroStory.HeraldToSpeechSeconds + 0.2);

      foreach (var topic in new[] { IntroHerald.WhoAreYouTopic, IntroHerald.WhereIsDoertheTopic })
      {
        AnswerTheHerald(topic);
      }

      return this;
    }

    /// <summary>Fights, standing still, until the master is beaten.</summary>
    internal LocalZoneDriver LoseTheFight()
    {
      for (var seconds = 0; !Zone.Story.MasterIsBeaten && seconds < 120; seconds++)
      {
        Run(1.0);
      }

      return this;
    }

    /// <summary>From the beaten master to the blade in their chest and the body alone in the dark.</summary>
    internal LocalZoneDriver TakeTheBlade()
    {
      Run(IntroStory.BeatenToHeraldSeconds + IntroHerald.ApproachSeconds + IntroStory.BladeToSpeechSeconds + 1.5);
      AnswerTheHerald(IntroHerald.HerNameTopic);
      Run(IntroStory.StabToBodySeconds + 0.2);
      return this;
    }

    /// <summary>The intro scene reports the blade absorbed, and the master talks back to the Herald until he is held.</summary>
    internal LocalZoneDriver RiseAndHoldTheHerald()
    {
      Zone.BladeAbsorbed();
      Run(IntroStory.RiseToSpeechSeconds + 0.2);
      AnswerTheHerald(IntroHerald.ItIsMineTopic);
      Run(IntroStory.RushSeconds + IntroStory.HeldToEruptionSeconds + 0.2);
      return this;
    }

    internal void UseTheSkill() => Send(new Envelope { ActivateSkill = new ActivateSkillCMSG { SkillLevel = 1 } });

    internal void AnswerTheHerald(int topicId) => Send(new Envelope
    {
      ConversationChoice = new ConversationChoiceCMSG { EntityId = IntroHerald.EntityId, TopicId = topicId }
    });

    /// <summary>Clicks a far tile, as the client does with no steps of its own, and lets the master walk.</summary>
    internal void WalkTo(long x, long y, double seconds)
    {
      var move = new MoveEntity { EntityId = IntroMaster.EntityId };
      move.Waypoints.Add(new Vec3 { X = x, Y = y, Z = IntroMap.GroundZ });
      Send(new Envelope { MoveEntity = move });
      Run(seconds);
    }

    internal void Answer(int topicId) => Send(new Envelope
    {
      ConversationChoice = new ConversationChoiceCMSG { EntityId = IntroDoerthe.EntityId, TopicId = topicId }
    });

    /// <summary>The conversations the master was shown, in order.</summary>
    internal IEnumerable<ConversationSMSG> Conversations => Replies.Where(r => r.Conversation != null).Select(r => r.Conversation);

    internal void Send(Envelope envelope) => Zone.Receive(envelope);

    /// <summary>Every component the zone sent for <paramref name="entityId"/>, oldest first.</summary>
    internal IEnumerable<ComponentDelta> ComponentsOf(ulong entityId) => Replies
      .Where(r => r.StateBatch != null)
      .SelectMany(r => r.StateBatch.Updates)
      .Where(u => u.EntityId == entityId)
      .SelectMany(u => u.Components);

    internal IEnumerable<Envelope.MessageOneofCase> ReplyCases => Replies.Select(r => r.MessageCase);

    internal int IndexOf(System.Func<Envelope, bool> match) => Replies.FindIndex(r => match(r));
  }
}
