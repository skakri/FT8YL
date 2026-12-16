package androidx.lifecycle;

public class MutableLiveData<T> {
    private volatile T value;
    /** How many values were published, so tests can count changes. */
    public volatile int posts;
    public MutableLiveData() { }
    public MutableLiveData(T value) { this.value = value; }
    public void postValue(T v) { value = v; posts++; }
    public void setValue(T v) { value = v; posts++; }
    public T getValue() { return value; }
    public void observeForever(Observer<? super T> o) { }
    public void removeObserver(Observer<? super T> o) { }
}
