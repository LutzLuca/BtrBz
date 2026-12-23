package com.github.lutzluca.btrbz.core.widgets.runtime;

import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("Prepared widget cache stamps")
class PreparedCacheStampTest {
    private final CacheToken relevant = CacheToken.named("relevant");
    private final CacheDependencies dependencies = CacheDependencies.of(this.relevant);
    private final WidgetCanvas canvas = new WidgetCanvas(10, 20, 300, 200);
    private final WidgetHostOptions options = WidgetHostOptions.runtime(true);
    private final WidgetSession session = session(1, 2);

    @Nested
    @DisplayName("matching")
    class Matching {
        @Test
        @DisplayName("identical inputs hit and unrelated tokens remain hits")
        void identicalAndUnrelated() {
            var stamp = PreparedCacheStamp.capture(session, canvas, options, "default", dependencies);
            var unrelated = CacheToken.named("unrelated");
            unrelated.invalidate("not consumed");

            Assertions.assertTrue(stamp.matches(session, canvas, options, "default", dependencies));
        }

        @Test
        @DisplayName("every universal host and session input misses independently")
        void universalInputs() {
            var stamp = PreparedCacheStamp.capture(session, canvas, options, "default", dependencies);

            Assertions.assertFalse(stamp.matches(session(2, 2), canvas, options, "default", dependencies));
            Assertions.assertFalse(stamp.matches(session(1, 3), canvas, options, "default", dependencies));
            Assertions.assertFalse(
                stamp.matches(session, new WidgetCanvas(11, 20, 300, 200), options, "default", dependencies));
            Assertions.assertFalse(
                stamp.matches(session, new WidgetCanvas(10, 20, 301, 200), options, "default", dependencies));
            Assertions.assertFalse(
                stamp.matches(session, canvas, WidgetHostOptions.runtime(false), "default", dependencies));
            Assertions.assertFalse(stamp.matches(session, canvas, options, "sign", dependencies));
            TextRenderRevision.invalidate();
            Assertions.assertFalse(stamp.matches(session, canvas, options, "default", dependencies));
            var causes = stamp.missCauses(session, canvas, options, "default", dependencies);
            Assertions.assertEquals(1, causes.size());
            Assertions.assertNull(causes.getFirst().dependency());
            Assertions.assertFalse(causes.getFirst().description().isBlank());
        }

        @Test
        @DisplayName("relevant token changes miss and retain owner diagnostics")
        void relevantDependency() {
            var stamp = PreparedCacheStamp.capture(session, canvas, options, "default", dependencies);
            relevant.invalidate("published value changed");

            Assertions.assertFalse(stamp.matches(session, canvas, options, "default", dependencies));
            var cause = stamp.missCauses(session, canvas, options, "default", dependencies).getFirst();
            Assertions.assertNotNull(cause.dependency());
            Assertions.assertEquals("relevant", cause.dependency().tokenName());
            Assertions.assertEquals("published value changed", cause.dependency().reason());
        }
    }

    @Test
    @DisplayName("direct miss diagnostics report one distinct cause per changed host field")
    void directDiagnostics() {
        var stamp = PreparedCacheStamp.capture(session, canvas, options, "default", dependencies);
        var changedOptions = WidgetHostOptions.management(
            WidgetId.parse("btrbz:test"), Set.of(), Map.of());
        var causes = stamp.missCauses(
            session(2, 3), new WidgetCanvas(11, 21, 301, 201),
            changedOptions, "sign", dependencies);

        Assertions.assertEquals(6, causes.size());
        Assertions.assertTrue(causes.stream().allMatch(cause -> cause.dependency() == null));
        Assertions.assertEquals(6, causes.stream().map(WidgetCacheMissCause::description).distinct().count());
    }

    private static WidgetSession session(long id, long contextRevision) {
        return new WidgetSession(
            id, true, false,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), contextRevision);
    }
}
