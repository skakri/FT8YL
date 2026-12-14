package radio.yl3ask.ft8yl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import kotlinx.coroutines.flow.FlowKt;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlow;
import kotlinx.coroutines.flow.StateFlowKt;

/** Discovery packets arrive on a UDP worker. Publish stable lists for the UI. */
public abstract class RadioDiscovery<T> {
    private final MutableStateFlow<List<T>> found = StateFlowKt.MutableStateFlow(Collections.emptyList());
    public final StateFlow<List<T>> radios = FlowKt.asStateFlow(found);

    protected synchronized void discover(Predicate<T> matches, Supplier<T> create, java.util.function.Consumer<T> seen) {
        for (T radio : found.getValue()) {
            if (matches.test(radio)) {
                seen.accept(radio);
                return;
            }
        }
        List<T> next = new ArrayList<>(found.getValue());
        next.add(create.get());
        found.setValue(Collections.unmodifiableList(next));
    }

    public synchronized void expire(Predicate<T> offline) {
        List<T> next = new ArrayList<>(found.getValue());
        if (next.removeIf(offline)) found.setValue(Collections.unmodifiableList(next));
    }
}
