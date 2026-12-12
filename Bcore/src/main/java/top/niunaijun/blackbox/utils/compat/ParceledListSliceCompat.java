package top.niunaijun.blackbox.utils.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import black.android.content.pm.BRParceledListSlice;

public class ParceledListSliceCompat {

	public static boolean isReturnParceledListSlice(Method method) {
		if (method == null) return false;
		Class<?> rt = method.getReturnType();
		Class<?> sliceClass = BRParceledListSlice.getRealClass();
		return sliceClass != null && rt != null && sliceClass.isAssignableFrom(rt);
	}

	public static boolean isParceledListSlice(Object obj) {
		Class<?> sliceClass = BRParceledListSlice.getRealClass();
		return obj != null && sliceClass != null && sliceClass.isInstance(obj);
	}

	public static Object create(List<?> list) {
		return create(list, null);
	}

	public static Object create(List<?> list, Method method) {
		List<?> safeList = (list != null) ? list : Collections.emptyList();
		if (method != null) {
			Class<?> rt = method.getReturnType();
			Class<?> sliceClass = BRParceledListSlice.getRealClass();
			if (rt != null && rt != sliceClass && sliceClass != null && sliceClass.isAssignableFrom(rt)) {
				// Android 16+ introduced subclasses such as android.content.pm.PackageInfoList
				try {
					Constructor<?> ctor = rt.getDeclaredConstructor(List.class);
					ctor.setAccessible(true);
					return ctor.newInstance(safeList);
				} catch (Throwable ignored) {
				}
			}
		}

		Object slice = BRParceledListSlice.get()._new(safeList);
		if (slice != null) {
			return slice;
		} else {
			slice = BRParceledListSlice.get()._new();
		}
		for (Object item : safeList) {
			BRParceledListSlice.get(slice).append(item);
		}
		BRParceledListSlice.get(slice).setLastSlice(true);
		return slice;
	}
}
