package androidx.lifecycle;

public class MutableLiveData<T> extends LiveData<T> {
    public MutableLiveData() { }
    public MutableLiveData(T value) { super(value); }
    public void postValue(T v) { value = v; posts++; }
    public void setValue(T v) { value = v; posts++; }
}
