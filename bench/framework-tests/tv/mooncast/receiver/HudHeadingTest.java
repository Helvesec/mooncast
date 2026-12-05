package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import tv.mooncast.receiver.media.HudHeadingFixture;

/** The title and the line below it in the compiled Android layout. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, application = Application.class, qualifiers = "w960dp-h540dp-land-xhdpi")
public final class HudHeadingTest {
    public static final class Screen extends Activity {
        @Override protected void onCreate(Bundle saved) {
            setTheme(R.style.MirrorTheme);
            super.onCreate(saved);
            setContentView(R.layout.media_activity);
        }
    }

    @Test public void aChannelUsesTheReservedLineAndClearsWithTheHeading() {
        RuntimeEnvironment.setFontScale(2f);
        Screen screen = Robolectric.buildActivity(Screen.class).setup().get();
        MediaHud hud = new MediaHud(screen.findViewById(R.id.media_root));
        LinearLayout heading = screen.findViewById(R.id.media_hud_heading);
        TextView title = screen.findViewById(R.id.media_hud_title);
        TextView channel = screen.findViewById(R.id.media_hud_title_line);
        assertSame(title, heading.getChildAt(0));
        assertSame(channel, heading.getChildAt(1));
        assertEquals(LinearLayout.VERTICAL, heading.getOrientation());

        hud.show(HudHeadingFixture.of("Video", null, false));
        assertEquals("VIDEO", title.getText().toString());
        assertEquals(View.INVISIBLE, channel.getVisibility());
        int reserved = lineHeight(heading, channel);
        assertTrue(reserved > 0);

        hud.show(HudHeadingFixture.of("Video", "Channel", false));
        assertEquals(reserved, lineHeight(heading, channel));

        String longChannel = "チャネル".repeat(80);
        hud.show(HudHeadingFixture.of("Video", longChannel, false));
        assertEquals(longChannel, channel.getText().toString());
        assertEquals(View.VISIBLE, channel.getVisibility());
        assertEquals(1, channel.getMaxLines());
        assertEquals(TextUtils.TruncateAt.END, channel.getEllipsize());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES,
                channel.getImportantForAccessibility());
        lineHeight(heading, channel);
        assertEquals(1, channel.getLayout().getLineCount());
        assertTrue(channel.getLayout().getEllipsisCount(0) > 0);

        hud.show(HudHeadingFixture.of("Video", longChannel, true));
        assertEquals(View.GONE, title.getVisibility());
        assertEquals(View.INVISIBLE, channel.getVisibility());
        assertEquals("", channel.getText().toString());
        hud.show(HudHeadingFixture.of(null, "Chaîne", false));
        assertEquals(View.GONE, title.getVisibility());
        assertEquals(View.VISIBLE, channel.getVisibility());
        assertEquals("Chaîne", channel.getText().toString());
    }

    private static int lineHeight(LinearLayout heading, TextView channel) {
        heading.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return channel.getMeasuredHeight();
    }
}
