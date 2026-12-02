package dev.nonlog.xmostliked

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XSharedPreferences
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.reflect.Modifier

class MainHook : IXposedHookLoadPackage {

    companion object {
        private const val TAG = "[XMostLiked]"
        private const val TARGET_PACKAGE = "com.twitter.android"
        private const val MODULE_PACKAGE = "dev.nonlog.xmostliked"
        private const val PREFS_NAME = "prefs"
        const val KEY_DEFAULT_MODE = "default_reply_ranking_mode"
        const val MODE_LIKES = "Likes"
        const val MODE_RECENCY = "Recency"
        const val MODE_RELEVANCE = "Relevance"
        private const val KEY_INSTANCE_KEEPER = "post_detail_reply_ranking_mode"
    }

    private val prefs by lazy {
        XSharedPreferences(MODULE_PACKAGE, PREFS_NAME).apply {
            makeWorldReadable()
        }
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PACKAGE) return
        if (lpparam.processName != TARGET_PACKAGE) return

        val appInfo = lpparam.appInfo ?: return
        val targets = HookLocator.resolve(appInfo.sourceDir, appInfo.dataDir) ?: return
        val classLoader = lpparam.classLoader

        val rankingClass = XposedHelpers.findClassIfExists(targets.rankingModeClass, classLoader)
        if (rankingClass == null || !rankingClass.isEnum) {
            XposedBridge.log("$TAG Could not load enum class ${targets.rankingModeClass}")
            return
        }

        val relevanceEnum = resolveEnumConstant(rankingClass, MODE_RELEVANCE)
        val likesEnum = resolveEnumConstant(rankingClass, MODE_LIKES)
        val recencyEnum = resolveEnumConstant(rankingClass, MODE_RECENCY)
        if (relevanceEnum == null || likesEnum == null) {
            XposedBridge.log("$TAG Failed to resolve Relevance/Likes constants on ${rankingClass.name}")
            return
        }

        val resolveTargetEnum: () -> Any? = {
            when (currentMode()) {
                MODE_LIKES -> likesEnum
                MODE_RECENCY -> recencyEnum
                else -> null
            }
        }

        // Hook 1: PostDetailComponent InstanceKeeper initial StateFlow value ("post_detail_reply_ranking_mode")
        targets.instanceKeeperPut?.let { putTarget ->
            hookInstanceKeeperPut(classLoader, putTarget, relevanceEnum, resolveTargetEnum)
        }

        // Hook 2: Initial repository & prefetch constructors accepting TimelineRankingMode
        for (ctorTarget in targets.repoConstructors) {
            hookRepoConstructor(classLoader, ctorTarget, relevanceEnum, resolveTargetEnum)
        }
    }

    private fun currentMode(): String {
        return try {
            if (prefs.hasFileChanged()) {
                prefs.reload()
            }
            prefs.getString(KEY_DEFAULT_MODE, MODE_LIKES) ?: MODE_LIKES
        } catch (_: Throwable) {
            MODE_LIKES
        }
    }

    private fun hookInstanceKeeperPut(
        classLoader: ClassLoader,
        target: MethodTarget,
        relevanceEnum: Any,
        resolveTargetEnum: () -> Any?
    ) {
        try {
            val clazz = XposedHelpers.findClass(target.className, classLoader)
            val paramClasses = target.paramTypes.map { resolveType(it, classLoader) }.toTypedArray()
            XposedHelpers.findAndHookMethod(
                clazz,
                target.methodName,
                *paramClasses,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.args.size < 2 || param.args[0] != KEY_INSTANCE_KEEPER) return
                        val desiredEnum = resolveTargetEnum() ?: return
                        val wrapper = param.args[1] ?: return
                        if (updateWrappedStateFlow(wrapper, relevanceEnum, desiredEnum)) {
                            XposedBridge.log("$TAG Default reply sort applied (InstanceKeeper) -> $desiredEnum")
                        }
                    }
                }
            )
            XposedBridge.log("$TAG Hooked ${target.className}.${target.methodName}")
        } catch (t: Throwable) {
            XposedBridge.log("$TAG Failed to hook ${target.className}.${target.methodName}: ${t.message}")
        }
    }

    private fun hookRepoConstructor(
        classLoader: ClassLoader,
        target: MethodTarget,
        relevanceEnum: Any,
        resolveTargetEnum: () -> Any?
    ) {
        try {
            val clazz = XposedHelpers.findClass(target.className, classLoader)
            val paramClasses = target.paramTypes.map { resolveType(it, classLoader) }.toTypedArray()
            val idx = target.rankingParamIndex
            XposedHelpers.findAndHookConstructor(
                clazz,
                *paramClasses,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (idx !in param.args.indices) return
                        if (param.args[idx] !== relevanceEnum) return
                        val desiredEnum = resolveTargetEnum() ?: return
                        param.args[idx] = desiredEnum
                        XposedBridge.log("$TAG Default reply sort applied (${target.className}.<init>) -> $desiredEnum")
                    }
                }
            )
            XposedBridge.log("$TAG Hooked ${target.className}.<init> (arg #$idx)")
        } catch (t: Throwable) {
            XposedBridge.log("$TAG Failed to hook ${target.className}.<init>: ${t.message}")
        }
    }

    private fun updateWrappedStateFlow(wrapper: Any, expectedCurrent: Any, newValue: Any): Boolean {
        for (field in wrapper.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val candidate = field.get(wrapper) ?: continue
            val currentVal = readStateFlowValue(candidate) ?: continue
            if (currentVal !== expectedCurrent) continue
            if (writeStateFlowValue(candidate, expectedCurrent, newValue)) {
                return true
            }
        }
        return false
    }

    private fun readStateFlowValue(obj: Any): Any? {
        return try {
            val getter = obj.javaClass.methods.firstOrNull {
                it.name == "getValue" && it.parameterCount == 0
            } ?: return null
            getter.invoke(obj)
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeStateFlowValue(flow: Any, expected: Any, newValue: Any): Boolean {
        val cls = flow.javaClass
        // Try standard MutableStateFlow.setValue(Object)
        val setValue = cls.methods.firstOrNull {
            it.name == "setValue" && it.parameterCount == 1
        }
        if (setValue != null) {
            try {
                setValue.invoke(flow, newValue)
                if (readStateFlowValue(flow) === newValue) return true
            } catch (_: Throwable) {
            }
        }

        // Fallback: obfuscated StateFlowImpl.updateState(Object, Object): boolean or compareAndSet(Object, Object): boolean
        val casCandidates = cls.declaredMethods.filter { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterCount == 2 &&
                m.parameterTypes[0] == Any::class.java &&
                m.parameterTypes[1] == Any::class.java
        }
        for (method in casCandidates) {
            try {
                method.isAccessible = true
                method.invoke(flow, expected, newValue)
                if (readStateFlowValue(flow) === newValue) return true
                method.invoke(flow, null, newValue)
                if (readStateFlowValue(flow) === newValue) return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun resolveEnumConstant(enumClass: Class<*>, name: String): Any? {
        return enumClass.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == name }
    }

    private fun resolveType(typeName: String, classLoader: ClassLoader): Class<*> {
        return when (typeName) {
            "boolean" -> Boolean::class.javaPrimitiveType!!
            "byte" -> Byte::class.javaPrimitiveType!!
            "short" -> Short::class.javaPrimitiveType!!
            "int" -> Int::class.javaPrimitiveType!!
            "long" -> Long::class.javaPrimitiveType!!
            "float" -> Float::class.javaPrimitiveType!!
            "double" -> Double::class.javaPrimitiveType!!
            "char" -> Char::class.javaPrimitiveType!!
            "void" -> Void.TYPE
            else -> XposedHelpers.findClass(typeName, classLoader)
        }
    }
}
