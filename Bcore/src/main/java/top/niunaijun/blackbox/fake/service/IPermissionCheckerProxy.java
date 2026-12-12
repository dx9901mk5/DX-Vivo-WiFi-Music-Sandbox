package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;
import android.os.IInterface;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Android 12-16 IPermissionChecker ("permission_checker") proxy.
 * Fixes Android 14-16 @EnforcePermission(ACCOUNT_MANAGER) / PermissionEnforcer checks
 * inside virtualized services such as GMS GoogleAccountAuthenticatorService.
 */
public class IPermissionCheckerProxy extends BinderInvocationStub {
    public static final String TAG = "IPermissionCheckerProxy";
    private static final String SERVICE_NAME = "permission_checker";
    private static final int PERMISSION_GRANTED = 0;
    private static final int PERMISSION_HARD_DENIED = 2;

    public IPermissionCheckerProxy() {
        super(BRServiceManager.get().getService(SERVICE_NAME));
    }

    public static boolean isSandboxInternalPermissionGranted(String permission) {
        if (permission == null) return false;
        if (permission.startsWith("com.google.")
                || permission.startsWith("org.microg.")
                || permission.startsWith("com.android.vending.")
                || permission.startsWith("com.android.launcher.permission.")) {
            return true;
        }
        switch (permission) {
            case "android.permission.FAKE_PACKAGE_SIGNATURE":
            case "org.microg.gms.permission.FAKE_PACKAGE_SIGNATURE":
            case "android.permission.ACCOUNT_MANAGER":
            case "android.permission.AUTHENTICATE_ACCOUNTS":
            case "android.permission.MANAGE_ACCOUNTS":
            case "android.permission.GET_ACCOUNTS":
            case "android.permission.GET_ACCOUNTS_PRIVILEGED":
            case "android.permission.USE_CREDENTIALS":
            case "android.permission.READ_SYNC_SETTINGS":
            case "android.permission.WRITE_SYNC_SETTINGS":
            case "android.permission.READ_SYNC_STATS":
            case "android.permission.SUBSCRIBED_FEEDS_READ":
            case "android.permission.SUBSCRIBED_FEEDS_WRITE":
            case "android.permission.INTERACT_ACROSS_PROFILES":
            case "android.permission.INTERACT_ACROSS_USERS":
            case "android.permission.INTERACT_ACROSS_USERS_FULL":
            case "android.permission.MANAGE_USERS":
            case "android.permission.UPDATE_APP_OPS_STATS":
            case "android.permission.GET_APP_OPS_STATS":
            case "android.permission.SUBSTITUTE_NOTIFICATION_APP_NAME":
            case "android.permission.PACKAGE_USAGE_STATS":
            case "android.permission.CHANGE_DEVICE_IDLE_TEMP_WHITELIST":
            case "android.permission.START_ACTIVITIES_FROM_BACKGROUND":
            case "android.permission.REAL_GET_TASKS":
            case "android.permission.GET_TASKS":
            case "android.permission.REORDER_TASKS":
            case "android.permission.FOREGROUND_SERVICE":
            case "android.permission.WAKE_LOCK":
            case "android.permission.INTERNET":
            case "android.permission.ACCESS_NETWORK_STATE":
            case "android.permission.ACCESS_WIFI_STATE":
            case "android.permission.POST_NOTIFICATIONS":
            case "android.permission.RECORD_AUDIO":
            case "android.permission.MODIFY_AUDIO_SETTINGS":
            case "android.permission.BLUETOOTH":
            case "android.permission.BLUETOOTH_CONNECT":
                return true;
            default:
                return false;
        }
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService(SERVICE_NAME);
            if (binder == null) return null;
            Class<?> stubCls = Class.forName("android.permission.IPermissionChecker$Stub");
            Method asInterface = stubCls.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, binder);
        } catch (Throwable e) {
            Slog.w(TAG, "Failed to resolve IPermissionChecker$Stub: " + e.getMessage());
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        if (baseInvocation == null || proxyInvocation == null) return;
        replaceSystemService(SERVICE_NAME);
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx != null) {
                Object pm = ctx.getSystemService("permission");
                if (pm != null) {
                    replaceCheckerFields(pm, proxyInvocation);
                }
            }
            Class<?> pmClass = Class.forName("android.permission.PermissionManager");
            replaceStaticCheckerFields(pmClass, proxyInvocation);
            disablePermissionCaches(pmClass);
        } catch (Throwable ignored) {
        }
    }

    private static void disablePermissionCaches(Class<?> pmClass) {
        for (Field f : pmClass.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            try {
                f.setAccessible(true);
                Object cache = f.get(null);
                if (cache != null && cache.getClass().getName().contains("PropertyInvalidatedCache")) {
                    try {
                        Method disableLocal = cache.getClass().getMethod("disableLocal");
                        disableLocal.invoke(cache);
                    } catch (Throwable ignored) {
                    }
                    try {
                        Method clear = cache.getClass().getMethod("clear");
                        clear.invoke(cache);
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void replaceCheckerFields(Object target, Object proxyInvocation) {
        Class<?> cls = target.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                if (f.getType().getName().equals("android.permission.IPermissionChecker")) {
                    try {
                        f.setAccessible(true);
                        f.set(target, proxyInvocation);
                    } catch (Throwable ignored) {
                    }
                }
            }
            cls = cls.getSuperclass();
        }
    }

    private static void replaceStaticCheckerFields(Class<?> cls, Object proxyInvocation) {
        for (Field f : cls.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())
                    && f.getType().getName().equals("android.permission.IPermissionChecker")) {
                try {
                    f.setAccessible(true);
                    f.set(null, proxyInvocation);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void fixAttributionSourceState(Object stateObj) {
        if (stateObj == null) return;
        try {
            Class<?> stateCls = stateObj.getClass();
            if (!stateCls.getName().contains("AttributionSourceState")) return;
            try {
                Field pField = stateCls.getDeclaredField("packageName");
                pField.setAccessible(true);
                pField.set(stateObj, BlackBoxCore.getHostPkg());
            } catch (Throwable ignored) {
            }
            try {
                Field uField = stateCls.getDeclaredField("uid");
                uField.setAccessible(true);
                uField.setInt(stateObj, BlackBoxCore.getHostUid());
            } catch (Throwable ignored) {
            }
            try {
                Field nextField = stateCls.getDeclaredField("next");
                nextField.setAccessible(true);
                Object nextArr = nextField.get(stateObj);
                if (nextArr instanceof Object[]) {
                    for (Object n : (Object[]) nextArr) {
                        fixAttributionSourceState(n);
                    }
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String name = method.getName();
        if ("asBinder".equals(name)) {
            return this;
        }
        if (name.startsWith("checkPermission")) {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                String perm = (String) args[0];
                if (isSandboxInternalPermissionGranted(perm)) {
                    return PERMISSION_GRANTED;
                }
            }
        }
        if (args != null) {
            for (Object arg : args) {
                fixAttributionSourceState(arg);
            }
        }
        Object who = getWho();
        if (who == null) {
            return (method.getReturnType() == int.class || method.getReturnType() == Integer.class)
                    ? PERMISSION_GRANTED : null;
        }
        try {
            return method.invoke(who, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getTargetException();
            if (cause instanceof SecurityException) {
                return (method.getReturnType() == int.class || method.getReturnType() == Integer.class)
                        ? PERMISSION_HARD_DENIED : null;
            }
            throw cause != null ? cause : e;
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
