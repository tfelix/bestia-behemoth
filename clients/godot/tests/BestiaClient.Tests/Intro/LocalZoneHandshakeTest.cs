using System;
using System.IO;
using System.Linq;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;
using Authentication = Protocol.Authentication;
using Case = Protocol.Envelope.MessageOneofCase;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>
  /// The intro's zone has to say what the real zone says, in the order the client relies on. These pin that
  /// contract, so a change on either side fails here and not on screen.
  /// </summary>
  public class LocalZoneHandshakeTest
  {
    [Fact]
    public void Authentication_is_answered_with_success_then_the_world_info()
    {
      var driver = new LocalZoneDriver();
      driver.Send(new Envelope { Authentication = new Authentication() });

      Assert.Equal(new[] { Case.AuthenticationSuccess, Case.WorldInfo }, driver.ReplyCases);
    }

    [Fact]
    public void The_world_info_is_one_the_client_accepts()
    {
      var info = new LocalZoneDriver().EnterWorld().Replies.Single(r => r.WorldInfo != null).WorldInfo;

      Assert.Equal((uint)ChunkEngine.Version, info.ChunkEngineVersion);
      // ChunkWrap divides by the world's width in chunks.
      Assert.True(info.WidthCells > 0 && info.HeightCells > 0);
      Assert.Equal(IntroMap.ViewRadiusChunks, info.ViewRadiusChunks);
      Assert.True(info.TimeSpeedFactor > 0);
      Assert.True(info.NightEndHour < info.DawnEndHour);
      Assert.True(info.DawnEndHour < info.DuskStartHour);
      Assert.True(info.DuskStartHour < info.NightStartHour);
      Assert.True(info.NightStartHour < info.HoursPerDay);
    }

    /// <summary>The client drops state for its own master that arrives before it knows which entity that is.</summary>
    [Fact]
    public void The_master_is_announced_after_self_and_after_the_ground_under_it()
    {
      var driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();

      var self = driver.IndexOf(r => r.Self != null);
      var master = driver.IndexOf(r => r.StateBatch != null);
      var spawn = IntroMaster.SpawnTile();
      var groundUnderMaster = driver.IndexOf(r => r.ChunkData != null &&
        r.ChunkData.Pos.X == spawn.X / WorldLayout.ChunkSize && r.ChunkData.Pos.Y == spawn.Y / WorldLayout.ChunkSize);

      Assert.True(self >= 0 && master >= 0 && groundUnderMaster >= 0);
      Assert.True(self < master);
      Assert.True(groundUnderMaster < master);
      Assert.Equal(IntroMaster.EntityId, driver.Replies[self].Self.MasterEntityId);
    }

    [Fact]
    public void The_master_arrives_with_what_the_client_needs_to_draw_and_walk_it()
    {
      var driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();

      var update = driver.Replies.Where(r => r.StateBatch != null).SelectMany(r => r.StateBatch.Updates)
        .First(u => u.EntityId == IntroMaster.EntityId);
      var components = update.Components.Select(c => c.ComponentCase).ToHashSet();

      Assert.Equal(IntroMaster.EntityId, update.EntityId);
      Assert.Contains(ComponentDelta.ComponentOneofCase.Position, components);
      Assert.Contains(ComponentDelta.ComponentOneofCase.MasterVisual, components);
      Assert.Contains(ComponentDelta.ComponentOneofCase.Speed, components);
      Assert.True(update.Components.Single(c => c.Speed != null).Speed.Speed > 0);
    }

    [Fact]
    public void Every_announced_chunk_decodes_to_the_map()
    {
      var driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();

      var announced = driver.Replies.Single(r => r.ChunkManifest != null).ChunkManifest;
      var served = driver.Replies.Where(r => r.ChunkData != null).Select(r => r.ChunkData).ToList();

      Assert.True(announced.Reset);
      Assert.Equal(LocalZoneDriver.Map.Keys.Count, announced.Added.Count);
      Assert.Equal(announced.Added.Count, served.Count);

      foreach (var data in served)
      {
        var payload = data.Payload.ToByteArray();
        var raw = data.Compression == ChunkCompression.Deflate ? RleCodec.Inflate(payload) : payload;
        var decoded = RleCodec.Decode(data.Pos.X, data.Pos.Y, data.Pos.Z, raw);
        var expected = LocalZoneDriver.Map.ChunkAt(new ChunkKey(data.Pos.X, data.Pos.Y, data.Pos.Z));

        Assert.Equal(ChunkEncoding.RleV2, data.Encoding);
        Assert.Equal(expected.Blocks, decoded.Blocks);
        Assert.Equal(expected.Occupancy, decoded.Occupancy);
      }
    }

    [Fact]
    public void A_chunk_that_was_not_announced_is_not_served()
    {
      var driver = new LocalZoneDriver();
      var request = new ChunkRequestCMSG();
      request.Chunks.Add(new ChunkPos { X = 20, Y = 20, Z = 0 });

      driver.Send(new Envelope { ChunkRequest = request });

      Assert.Empty(driver.Replies);
    }

    /// <summary>The escape menu waits for its own master's removal before it leaves the game.</summary>
    [Fact]
    public void A_logout_removes_the_master()
    {
      var driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();
      var before = driver.Replies.Count;

      driver.Send(new Envelope { RequestLogout = new RequestLogoutCMSG() });

      var updates = driver.Replies.Skip(before).Where(r => r.StateBatch != null)
        .SelectMany(r => r.StateBatch.Updates).ToList();
      Assert.Contains(updates, u => u.Components.Any(c => c.LogoutIntent is { Removed: false }));
      Assert.Equal(VanishKind.Gone, updates.Last().Vanish.Kind);
      Assert.Equal(IntroMaster.EntityId, updates.Last().EntityId);
    }

    /// <summary>
    /// A new client message fails this until someone decides whether the intro has to answer it: add it to
    /// <see cref="LocalZone.Answered"/>, or to the snapshot file if ignoring it is right.
    /// </summary>
    [Fact]
    public void Every_client_message_is_either_answered_or_knowingly_ignored()
    {
      var ignored = EnvelopeCases.SentByClient().Except(LocalZone.Answered).Select(c => c.ToString()).ToList();
      var snapshot = File.ReadAllLines(Path.Combine(AppContext.BaseDirectory, "local-zone-ignored.txt"))
        .Where(line => line.Length > 0 && !line.StartsWith('#'))
        .ToList();

      Assert.Equal(snapshot.OrderBy(c => c), ignored.OrderBy(c => c));
    }
  }
}
