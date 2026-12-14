package androidx.lifecycle;

public class MutableLiveData<T> {
    private volatile T value;
    public MutableLiveData() { }
    public MutableLiveData(T value) { this.value = value; }
    public void postValue(T v) { value = v; }
    public void setValue(T v) { value = v; }
    public T getValue() { return value; }
    public void observeForever(Observer<? super T> o) { }
    public void removeObserver(Observer<? super T> o) { }
}
