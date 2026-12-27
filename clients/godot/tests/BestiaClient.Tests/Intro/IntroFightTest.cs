using System.Linq;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>The fight at the stone circle: crawlers from the rifts, a Herald that cannot be harmed, a defeat that always comes.</summary>
  public class IntroFightTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp().AskTheHeraldForDoerthe();

    [Fact]
    public void Rift_crawlers_come_out_of_the_four_small_rifts()
    {
      _driver.Run(IntroFight.CrawlerWaveSeconds * 2 + 0.1);
      var crawlers = Enumerable.Range(0, IntroFight.FirstCrawlers + 2).Select(i => IntroFight.FirstCrawlerId + (ulong)i).ToList();

      foreach (var (crawler, portal) in crawlers.Zip(IntroHerald.PortalTiles))
      {
        var spawn = _driver.ComponentsOf(crawler).ToList();
        Assert.Equal(IntroFight.CrawlerBestiaId, spawn.Single(c => c.Visual != null).Visual.Id);
        Assert.Equal((portal.X, portal.Y), ((int)spawn.First(c => c.Position != null).Position.Position.X,
          (int)spawn.First(c => c.Position != null).Position.Position.Y));
      }
    }

    [Fact]
    public void The_crawlers_reach_the_master_and_bite()
    {
      _driver.Run(20.0);

      var bites = _driver.Replies.Where(r => r.DamageEntity?.EntityId == IntroMaster.EntityId).Select(r => r.DamageEntity).ToList();
      Assert.Contains(bites, b => b.SourceEntityId >= IntroFight.FirstCrawlerId && b.Type == DamageType.Normal);
      Assert.True(MasterHealth() < IntroMaster.MaxHealth);
    }

    [Fact]
    public void Three_swings_of_the_hatchet_kill_a_crawler()
    {
      var biter = WaitForABite();

      _driver.Send(new Envelope { AttackEntity = new AttackEntityCMSG { EntityId = biter } });
      _driver.Run(3.1);

      var hits = _driver.Replies.Count(r => r.DamageEntity?.EntityId == biter && r.DamageEntity.Damage > 0);
      Assert.Equal(3, hits);
      var end = _driver.Replies.Where(r => r.StateBatch != null).SelectMany(r => r.StateBatch.Updates).Last(u => u.EntityId == biter);
      Assert.Equal(VanishKind.Death, end.Vanish.Kind);
    }

    [Fact]
    public void The_Herald_blocks_every_blow()
    {
      _driver.Run(IntroFight.HeraldJoinsAfterSeconds + 6.0);

      _driver.Send(new Envelope { AttackEntity = new AttackEntityCMSG { EntityId = IntroHerald.EntityId } });
      _driver.Run(3.0);

      var blows = _driver.Replies.Where(r => r.DamageEntity?.EntityId == IntroHerald.EntityId).Select(r => r.DamageEntity).ToList();
      Assert.NotEmpty(blows);
      Assert.All(blows, b => Assert.Equal((0u, DamageType.Block), (b.Damage, b.Type)));
    }

    /// <summary>Standing still, the master is beaten in half a minute or so, which ends the fight without killing them.</summary>
    [Fact]
    public void The_master_is_always_beaten_and_then_nothing_more_strikes()
    {
      var seconds = 0;
      while (!_driver.Zone.Story.MasterIsBeaten && seconds < 120)
      {
        _driver.Run(1.0);
        seconds++;
      }

      // A player who only stands there lasts about half a minute, long enough for the Herald to join in; one who
      // fights lasts longer, up to the last blow.
      Assert.InRange(seconds, (int)IntroFight.HeraldJoinsAfterSeconds + 10, (int)IntroFight.FinishingBlowSeconds + 1);
      Assert.Equal(IntroFight.BeatenHealth, MasterHealth());
      Assert.Contains(IntroStory.Cues.MasterBeaten, _driver.Cues);
      Assert.DoesNotContain(_driver.ComponentsOf(IntroMaster.EntityId), c => c.Dead != null);

      var blowsSoFar = _driver.Replies.Count(r => r.DamageEntity != null);
      _driver.Run(10.0);
      Assert.Equal(blowsSoFar, _driver.Replies.Count(r => r.DamageEntity != null));
    }

    [Fact]
    public void The_beaten_master_is_rooted_and_the_crawlers_are_gone_for_good()
    {
      _driver.LoseTheFight();

      var master = _driver.ComponentsOf(IntroMaster.EntityId).ToList();
      Assert.Equal(LocalZone.ImmobilizedEffectId, master.Last(c => c.Effects != null).Effects.Effects.Single().EffectId);
      Assert.Equal(0f, master.Last(c => c.Speed != null).Speed.Speed);

      _driver.Run(5.0);
      var updates = _driver.Replies.Where(r => r.StateBatch != null).SelectMany(r => r.StateBatch.Updates).ToList();
      var crawlers = updates.Select(u => u.EntityId)
        .Where(id => id is >= IntroFight.FirstCrawlerId and < IntroFight.FirstCrawlerId + 1000).ToHashSet();
      Assert.NotEmpty(crawlers);
      // Any word about an entity after its vanish would bring it back on the client.
      Assert.All(crawlers, id => Assert.NotNull(updates.Last(u => u.EntityId == id).Vanish));
      Assert.DoesNotContain(updates, u => u.EntityId == IntroHerald.EntityId && u.Vanish != null);
    }

    private ulong WaitForABite()
    {
      for (var i = 0; i < 40; i++)
      {
        _driver.Run(0.5);
        var bite = _driver.Replies.FirstOrDefault(r => r.DamageEntity?.EntityId == IntroMaster.EntityId &&
                                                       r.DamageEntity.SourceEntityId >= IntroFight.FirstCrawlerId);
        if (bite != null)
        {
          return bite.DamageEntity.SourceEntityId;
        }
      }

      throw new Xunit.Sdk.XunitException("no crawler reached the master");
    }

    private uint MasterHealth() =>
      _driver.ComponentsOf(IntroMaster.EntityId).Last(c => c.Health != null).Health.Current;
  }
}
