package moe.shizuku.api;

import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

/** Wire format Shevery uses to hand over its binder. The class name must match. */
public class BinderContainer implements Parcelable {
    public final IBinder binder;

    public BinderContainer(IBinder binder) { this.binder = binder; }

    @Override public int describeContents() { return 0; }

    @Override public void writeToParcel(Parcel dest, int flags) { dest.writeStrongBinder(binder); }

    public static final Creator<BinderContainer> CREATOR = new Creator<BinderContainer>() {
        @Override public BinderContainer createFromParcel(Parcel in) { return new BinderContainer(in.readStrongBinder()); }
        @Override public BinderContainer[] newArray(int size) { return new BinderContainer[size]; }
    };
}
