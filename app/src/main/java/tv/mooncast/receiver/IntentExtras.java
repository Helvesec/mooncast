package tv.mooncast.receiver;

import android.content.Intent;

/** The extras of a start request of the system, for {@link BenchRequest}. */
final class IntentExtras implements BenchRequest.Extras {
    private final Intent request;

    IntentExtras(Intent request) {
        this.request = request;
    }

    @Override public boolean has(String name) {
        return request.hasExtra(name);
    }

    @Override public int number(String name) {
        return request.getIntExtra(name, 0);
    }

    @Override public String text(String name) {
        return request.getStringExtra(name);
    }

    @Override public boolean flag(String name, boolean absent) {
        return request.getBooleanExtra(name, absent);
    }
}
