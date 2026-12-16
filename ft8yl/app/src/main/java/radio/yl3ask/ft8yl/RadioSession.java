package radio.yl3ask.ft8yl;

import android.content.Context;
import androidx.annotation.MainThread;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.ViewModelStore;
import androidx.lifecycle.ViewModelStoreOwner;

/**
 * One store per radio session. Activity restoration can request the model before
 * the foreground service starts. The service takes ownership until shutdown.
 * Only application context is retained. All transitions run on the main thread.
 */
@MainThread
public final class RadioSession implements ViewModelStoreOwner, AutoCloseable {
    private final AppContext application;
    private final ViewModelStore store = new ViewModelStore();
    final MainViewModel model;

    private RadioSession(AppContext application) {
        this.application = application;
        model = new ViewModelProvider(this, new ViewModelProvider.AndroidViewModelFactory(application))
                .get(MainViewModel.class);
    }

    @Override public ViewModelStore getViewModelStore() { return store; }

    /** An activity that owns the session's model for the fragments it hosts. */
    public interface Host { MainViewModel radioModel(); }

    /** A fragment's model: its host's, so attaching a fragment never creates a session. */
    public static MainViewModel host(androidx.fragment.app.Fragment fragment) {
        return ((Host) fragment.requireActivity()).radioModel();
    }

    /** For activities only: a restored activity may need the model before the service starts. */
    public static MainViewModel model(Context context) {
        AppContext app = (AppContext) context.getApplicationContext();
        if (app.session == null) app.session = new RadioSession(app);
        return app.session.model;
    }

    @Override public void close() {
        if (application.session != this) return;
        application.session = null;
        store.clear();
    }
}
