package androidx.lifecycle;

/** Test stub: the readable side of MutableLiveData. */
public class LiveData<T> {
    volatile T value;
    /** How many values were published, so tests can count changes. */
    public volatile int posts;
    public LiveData() { }
    public LiveData(T value) { this.value = value; }
    public T getValue() { return value; }
    public void observeForever(Observer<? super T> o) { }
    public void removeObserver(Observer<? super T> o) { }
}
