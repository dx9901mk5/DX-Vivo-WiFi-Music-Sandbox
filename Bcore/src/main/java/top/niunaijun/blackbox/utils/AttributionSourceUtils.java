package top.niunaijun.blackbox.utils;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.compat.ContextCompat;
import top.niunaijun.blackbox.utils.Slog;


public class AttributionSourceUtils {
    private static final String TAG = "AttributionSourceUtils";

    private static String getAttributionPackageName() {
        return BlackBoxCore.getHostPkg();
    }

    public static void fixAttributionSourceInArgs(Object[] args) {
        fixAttributionSourceInArgs(args, getAttributionPackageName(), BlackBoxCore.getHostUid());
    }

    public static void fixAttributionSourceInArgs(Object[] args, String targetPkg, int targetUid) {
        if (args == null) return;
        String safePkg = (targetPkg != null && !targetPkg.isEmpty()) ? targetPkg : getAttributionPackageName();
        int safeUid = (targetUid > 0) ? targetUid : BlackBoxCore.getHostUid();

        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg != null && arg.getClass().getName().contains("AttributionSource")) {
                try {
                    ContextCompat.fixAttributionSourceState(arg, safePkg, safeUid);
                    fixAttributionSourceUid(arg, safePkg, safeUid);
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to fix AttributionSource in args: " + e.getMessage());
                }
            } else if (arg instanceof Object[]) {
                fixAttributionSourceInArgs((Object[]) arg, safePkg, safeUid);
            }
        }

        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg != null && arg.getClass().getName().contains("Bundle")) {
                try {
                    fixAttributionSourceInBundle(arg, safePkg, safeUid);
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to fix AttributionSource in Bundle: " + e.getMessage());
                }
            }
        }
    }

    public static void fixAttributionSourceUid(Object attributionSource) {
        fixAttributionSourceUid(attributionSource, getAttributionPackageName(), BlackBoxCore.getHostUid());
    }

    public static void fixAttributionSourceUid(Object attributionSource, String targetPkg, int targetUid) {
        try {
            if (attributionSource == null) return;
            ContextCompat.fixAttributionSourceState(attributionSource, targetPkg, targetUid);

            Class<?> attributionSourceClass = attributionSource.getClass();

            try {
                java.lang.reflect.Field stateField = attributionSourceClass.getDeclaredField("mAttributionSourceState");
                stateField.setAccessible(true);
                Object stateObj = stateField.get(attributionSource);
                if (stateObj != null) {
                    Class<?> stateCls = stateObj.getClass();
                    try {
                        java.lang.reflect.Field pField = stateCls.getDeclaredField("packageName");
                        pField.setAccessible(true);
                        pField.set(stateObj, targetPkg);
                    } catch (Throwable ignored) {}
                    try {
                        java.lang.reflect.Field uField = stateCls.getDeclaredField("uid");
                        uField.setAccessible(true);
                        uField.setInt(stateObj, targetUid);
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}

            String[] uidFieldNames = {"mUid", "uid", "mCallingUid", "callingUid", "mSourceUid", "sourceUid"};
            for (String fieldName : uidFieldNames) {
                try {
                    java.lang.reflect.Field uidField = attributionSourceClass.getDeclaredField(fieldName);
                    uidField.setAccessible(true);
                    uidField.set(attributionSource, targetUid);
                    break;
                } catch (NoSuchFieldException ignored) {
                }
            }

            String[] packageFieldNames = {"mPackageName", "packageName", "mSourcePackage", "sourcePackage"};
            for (String fieldName : packageFieldNames) {
                try {
                    java.lang.reflect.Field packageField = attributionSourceClass.getDeclaredField(fieldName);
                    packageField.setAccessible(true);
                    packageField.set(attributionSource, targetPkg);
                    break;
                } catch (NoSuchFieldException ignored) {
                }
            }

            try {
                java.lang.reflect.Method getNext = attributionSourceClass.getMethod("getNext");
                Object next = getNext.invoke(attributionSource);
                if (next != null) {
                    fixAttributionSourceUid(next, targetPkg, targetUid);
                }
            } catch (Throwable ignored) {}
        } catch (Exception e) {
            Slog.w(TAG, "Error fixing AttributionSource UID: " + e.getMessage());
        }
    }

    public static void fixAttributionSourceInBundle(Object bundle) {
        fixAttributionSourceInBundle(bundle, getAttributionPackageName(), BlackBoxCore.getHostUid());
    }

    public static void fixAttributionSourceInBundle(Object bundle, String targetPkg, int targetUid) {
        try {
            if (bundle == null) return;
            java.lang.reflect.Method keySetMethod = bundle.getClass().getMethod("keySet");
            java.util.Set<String> keys = (java.util.Set<String>) keySetMethod.invoke(bundle);

            for (String key : keys) {
                try {
                    java.lang.reflect.Method getMethod = bundle.getClass().getMethod("get", String.class);
                    Object value = getMethod.invoke(bundle, key);

                    if (value != null && value.getClass().getName().contains("AttributionSource")) {
                        fixAttributionSourceUid(value, targetPkg, targetUid);
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            Slog.w(TAG, "Error fixing AttributionSource in Bundle: " + e.getMessage());
        }
    }

    
    public static Object createSafeAttributionSource() {
        try {
            
            Class<?> attributionSourceClass = Class.forName("android.content.AttributionSource");
            
            
            Object attributionSource = null;
            
            try {
                
                java.lang.reflect.Constructor<?> constructor = attributionSourceClass.getDeclaredConstructor(int.class, String.class);
                constructor.setAccessible(true);
                attributionSource = constructor.newInstance(BlackBoxCore.getHostUid(), getAttributionPackageName());
            } catch (Exception e) {
                try {
                    
                    java.lang.reflect.Constructor<?> constructor = attributionSourceClass.getDeclaredConstructor();
                    constructor.setAccessible(true);
                    attributionSource = constructor.newInstance();
                    
                    
                    fixAttributionSourceUid(attributionSource);
                } catch (Exception e2) {
                    Slog.w(TAG, "Could not create safe AttributionSource: " + e2.getMessage());
                    return null;
                }
            }
            
            return attributionSource;
        } catch (Exception e) {
            Slog.w(TAG, "Error creating safe AttributionSource: " + e.getMessage());
            return null;
        }
    }

    
    public static boolean validateAttributionSource(Object attributionSource) {
        try {
            if (attributionSource == null) return false;
            
            
            Class<?> attributionSourceClass = attributionSource.getClass();
            String[] uidFieldNames = {"mUid", "uid", "mCallingUid", "callingUid", "mSourceUid", "sourceUid"};
            
            for (String fieldName : uidFieldNames) {
                try {
                    java.lang.reflect.Field uidField = attributionSourceClass.getDeclaredField(fieldName);
                    uidField.setAccessible(true);
                    Object uidValue = uidField.get(attributionSource);
                    if (uidValue instanceof Integer) {
                        int uid = (Integer) uidValue;
                        if (uid > 0) {
                            Slog.d(TAG, "AttributionSource UID validation passed: " + uid);
                            return true;
                        }
                    }
                } catch (Exception e) {
                    
                }
            }
            
            
            Slog.w(TAG, "AttributionSource validation failed, attempting to fix");
            fixAttributionSourceUid(attributionSource);
            return true;
            
        } catch (Exception e) {
            Slog.w(TAG, "Error validating AttributionSource: " + e.getMessage());
            return false;
        }
    }
}
