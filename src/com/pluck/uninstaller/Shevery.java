package com.pluck.uninstaller;

import android.content.Context;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import moe.shizuku.api.BinderContainer;

/** Minimal client for Shevery's privilege service (native, non-stub path). */
final class Shevery {
    static final String MANAGER = "com.hamondev.shevery";
    private static final String SERVICE = "moe.shizuku.server.IShizukuService";
    private static final String APP = "moe.shizuku.server.IShizukuApplication";
    private static final String PROCESS = "moe.shizuku.server.IRemoteProcess";
    private static final String EXTRA_BINDER = "com.hamondev.shevery.intent.extra.BINDER";

    // AIDL transaction codes (declared id + 1)
    private static final int NEW_PROCESS = 8;
    private static final int REQUEST_PERMISSION = 15;
    private static final int CHECK_SELF_PERMISSION = 16;
    private static final int ATTACH_APPLICATION = 18;

    interface Listener { void onStateChanged(); }

    static volatile Listener listener;
    private static volatile IBinder server;

    private static final Binder CLIENT = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == 2 || code == 3) { // bindApplication, dispatchRequestPermissionResult
                data.enforceInterface(APP);
                notifyChanged();
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    private static void notifyChanged() {
        Listener l = listener;
        if (l != null) l.onStateChanged();
    }

    static boolean alive() {
        IBinder b = server;
        return b != null && b.pingBinder();
    }

    static IBinder binderFrom(Bundle bundle) {
        if (bundle == null) return null;
        bundle.setClassLoader(BinderContainer.class.getClassLoader());
        BinderContainer c = bundle.getParcelable(EXTRA_BINDER);
        return c == null ? null : c.binder;
    }

    /** Asks the Shevery manager for the running service. Safe to call repeatedly. */
    static void connect(Context context) {
        if (alive()) return;
        String authority = MANAGER + ".shevery";
        ProviderInfo info = context.getPackageManager().resolveContentProvider(authority, 0);
        if (info == null || !MANAGER.equals(info.packageName)) return;
        try {
            Bundle reply = context.getContentResolver().call(
                    Uri.parse("content://" + authority), "requestBinder", context.getPackageName(), new Bundle());
            onBinder(binderFrom(reply), context.getPackageName());
        } catch (Throwable ignored) {
            // Manager not ready; the service also pushes its binder to BinderProvider.
        }
    }

    static synchronized void onBinder(IBinder binder, String packageName) {
        if (binder == null || !binder.pingBinder() || (binder == server && alive())) return;
        Bundle args = new Bundle();
        args.putInt("shizuku:attach-api-version", 14);
        args.putString("shizuku:attach-package-name", packageName);
        args.putString("shevery:attach-client-channel", "shevery_native");
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE);
            data.writeStrongBinder(CLIENT);
            data.writeInt(1);
            args.writeToParcel(data, 0);
            binder.transact(ATTACH_APPLICATION, data, reply, 0);
            reply.readException();
            server = binder;
        } catch (Throwable e) {
            server = null;
        } finally {
            reply.recycle();
            data.recycle();
        }
        notifyChanged();
    }

    private static Parcel call(IBinder target, String descriptor, int code, Parcel data) throws RemoteException {
        Parcel reply = Parcel.obtain();
        if (!target.transact(code, data, reply, 0)) {
            reply.recycle();
            throw new RemoteException("Unsupported call " + code);
        }
        reply.readException();
        return reply;
    }

    private static Parcel data(String descriptor) {
        Parcel p = Parcel.obtain();
        p.writeInterfaceToken(descriptor);
        return p;
    }

    static boolean granted() {
        if (!alive()) return false;
        Parcel d = data(SERVICE);
        try {
            Parcel r = call(server, SERVICE, CHECK_SELF_PERMISSION, d);
            boolean ok = r.readInt() != 0;
            r.recycle();
            return ok;
        } catch (Throwable e) {
            return false;
        } finally {
            d.recycle();
        }
    }

    static void requestPermission() {
        if (!alive()) return;
        Parcel d = data(SERVICE);
        try {
            d.writeInt(1);
            call(server, SERVICE, REQUEST_PERMISSION, d).recycle();
        } catch (Throwable ignored) {
        } finally {
            d.recycle();
        }
    }

    /** Runs a command with Shevery's privileges. No shell is involved. Call off the main thread. */
    static String run(String... cmd) throws Exception {
        if (!alive()) throw new IOException("Shevery is not running");
        Parcel d = data(SERVICE);
        d.writeStringArray(cmd);
        d.writeStringArray(null);
        d.writeString(null);
        Parcel r = call(server, SERVICE, NEW_PROCESS, d);
        IBinder process = r.readStrongBinder();
        r.recycle();
        d.recycle();
        if (process == null) throw new IOException("Could not start command");
        try {
            close(pipe(process, 1)); // stdin
            String out = read(pipe(process, 2));
            String err = read(pipe(process, 3));
            Parcel w = data(PROCESS);
            call(process, PROCESS, 4, w).recycle(); // waitFor
            w.recycle();
            return (out + "\n" + err).trim();
        } finally {
            Parcel k = data(PROCESS);
            try { call(process, PROCESS, 6, k).recycle(); } catch (Throwable ignored) { }
            k.recycle();
        }
    }

    private static ParcelFileDescriptor pipe(IBinder process, int code) throws RemoteException {
        Parcel d = data(PROCESS);
        Parcel r = call(process, PROCESS, code, d);
        ParcelFileDescriptor fd = r.readInt() != 0 ? ParcelFileDescriptor.CREATOR.createFromParcel(r) : null;
        r.recycle();
        d.recycle();
        return fd;
    }

    private static void close(ParcelFileDescriptor fd) {
        if (fd != null) try { fd.close(); } catch (IOException ignored) { }
    }

    private static String read(ParcelFileDescriptor fd) throws IOException {
        if (fd == null) return "";
        InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }
}
