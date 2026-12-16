package com.optikpi.push.rich;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public class RichPushPrefetchTest {
  // Not http(s): the downloads end at once with no image, without the network.
  private static final java.util.List<String> SLIDES = Arrays.asList("slide-1", "slide-2");

  @Test
  public void aDiscardedPrefetchLeavesNoExpiryHoldingItsBitmaps() {
    RichPush.prefetch("test", 1, RichPush.CAROUSEL, SLIDES);
    assertEquals(1, RichPush.pendingExpiries());
    RichPush.discardPrefetch("test", 1);
    assertEquals(0, RichPush.pendingExpiries());
  }

  @Test
  public void aReplacedPrefetchStopsTheOldExpiry() {
    RichPush.prefetch("test", 2, RichPush.CAROUSEL, SLIDES);
    RichPush.prefetch("test", 2, RichPush.CAROUSEL, SLIDES);
    assertEquals(1, RichPush.pendingExpiries());
    RichPush.discardPrefetch("test", 2);
    assertEquals(0, RichPush.pendingExpiries());
  }
}
