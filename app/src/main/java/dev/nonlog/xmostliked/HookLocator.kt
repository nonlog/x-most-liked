package dev.nonlog.xmostliked

import de.robv.android.xposed.XposedBridge
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.DexKitBridge
import java.io.File

internal data class MethodTarget(
    val className: String,
    val methodName: String,
    val paramTypes: List<String>,
    val rankingParamIndex: Int = -1
)

internal data class HookTargets(
    val apkFingerprint: String,
    val rankingModeClass: String,
    val instanceKeeperPut: MethodTarget?,
    val repoConstructors: List<MethodTarget>
)

internal object HookLocator {
    private const val TAG = "[XMostLiked]"
    private const val CACHE_SCHEMA_VERSION = 1
    private const val CACHE_FILE_NAME = "x_most_liked_hooks.json"

    fun resolve(apkPath: String, dataDir: String): HookTargets? {
        val apkFile = File(apkPath)
        val fingerprint = "$CACHE_SCHEMA_VERSION:${apkFile.length()}:${apkFile.lastModified()}"
        val cacheFile = File(File(dataDir, "code_cache"), CACHE_FILE_NAME)

        loadCache(cacheFile, fingerprint)?.let { cached ->
            XposedBridge.log("$TAG Loaded cached hook targets for $fingerprint")
            return cached
        }

        val startMs = System.currentTimeMillis()
        val discovered = runDexKit(apkPath, fingerprint) ?: return null
        val elapsedMs = System.currentTimeMillis() - startMs
        XposedBridge.log(
            "$TAG DexKit resolved targets in ${elapsedMs}ms: " +
                "enum=${discovered.rankingModeClass}, " +
                "put=${discovered.instanceKeeperPut?.className}->${discovered.instanceKeeperPut?.methodName}, " +
                "repoCtors=${discovered.repoConstructors.size}"
        )
        saveCache(cacheFile, discovered)
        return discovered
    }

    private fun runDexKit(apkPath: String, fingerprint: String): HookTargets? {
        return try {
            System.loadLibrary("dexkit")
            DexKitBridge.create(apkPath).use { bridge ->
                // 1. Locate TimelineRankingMode enum (Recency, Relevance, Likes)
                val rankingClassData = bridge.findClass {
                    searchPackages("com.x.models")
                    matcher {
                        superClass = "java.lang.Enum"
                        fields {
                            add { name = "Recency" }
                            add { name = "Relevance" }
                            add { name = "Likes" }
                        }
                    }
                }.firstOrNull() ?: bridge.findClass {
                    matcher {
                        superClass = "java.lang.Enum"
                        fields {
                            add { name = "Recency" }
                            add { name = "Relevance" }
                            add { name = "Likes" }
                        }
                    }
                }.firstOrNull()

                if (rankingClassData == null) {
                    XposedBridge.log("$TAG Failed to locate TimelineRankingMode enum")
                    return null
                }
                val rankingModeClass = rankingClassData.name

                // 2. Locate InstanceKeeper.put(Object, InstanceKeeper$Instance) invoked next to "post_detail_reply_ranking_mode"
                val postDetailMethods = bridge.findMethod {
                    searchPackages("com.x.postdetail")
                    matcher {
                        usingStrings("post_detail_reply_ranking_mode")
                    }
                }
                var putTarget: MethodTarget? = null
                for (method in postDetailMethods) {
                    val invoked = method.invokes.firstOrNull { callee ->
                        val params = callee.paramTypeNames
                        callee.returnTypeName == "void" &&
                            params.size == 2 &&
                            params[0] == "java.lang.Object" &&
                            params[1].startsWith("com.arkivanov.essenty.instancekeeper.")
                    }
                    if (invoked != null) {
                        putTarget = MethodTarget(
                            className = invoked.className,
                            methodName = invoked.name,
                            paramTypes = invoked.paramTypeNames
                        )
                        break
                    }
                }

                // 3. Locate all constructors in com.x.repositories.post accepting TimelineRankingMode
                val repoCtors = bridge.findMethod {
                    searchPackages("com.x.repositories.post")
                    matcher {
                        name = "<init>"
                    }
                }.mapNotNull { method ->
                    val idx = method.paramTypeNames.indexOf(rankingModeClass)
                    if (idx >= 0) {
                        MethodTarget(
                            className = method.className,
                            methodName = "<init>",
                            paramTypes = method.paramTypeNames,
                            rankingParamIndex = idx
                        )
                    } else {
                        null
                    }
                }

                HookTargets(
                    apkFingerprint = fingerprint,
                    rankingModeClass = rankingModeClass,
                    instanceKeeperPut = putTarget,
                    repoConstructors = repoCtors
                )
            }
        } catch (t: Throwable) {
            XposedBridge.log("$TAG DexKit scan failed: ${t.message}")
            XposedBridge.log(t)
            null
        }
    }

    private fun loadCache(cacheFile: File, expectedFingerprint: String): HookTargets? {
        return try {
            if (!cacheFile.isFile) return null
            val json = JSONObject(cacheFile.readText())
            if (json.optString("apkFingerprint") != expectedFingerprint) return null
            val rankingModeClass = json.optString("rankingModeClass")
            if (rankingModeClass.isEmpty()) return null

            val putTarget = json.optJSONObject("instanceKeeperPut")?.let(::parseMethodTarget)
            val ctorsJson = json.optJSONArray("repoConstructors") ?: JSONArray()
            val ctors = buildList {
                for (i in 0 until ctorsJson.length()) {
                    add(parseMethodTarget(ctorsJson.getJSONObject(i)))
                }
            }
            HookTargets(expectedFingerprint, rankingModeClass, putTarget, ctors)
        } catch (_: Throwable) {
            null
        }
    }

    private fun saveCache(cacheFile: File, targets: HookTargets) {
        try {
            cacheFile.parentFile?.mkdirs()
            val json = JSONObject().apply {
                put("apkFingerprint", targets.apkFingerprint)
                put("rankingModeClass", targets.rankingModeClass)
                targets.instanceKeeperPut?.let { put("instanceKeeperPut", serializeMethodTarget(it)) }
                val ctors = JSONArray()
                targets.repoConstructors.forEach { ctors.put(serializeMethodTarget(it)) }
                put("repoConstructors", ctors)
            }
            cacheFile.writeText(json.toString())
        } catch (t: Throwable) {
            XposedBridge.log("$TAG Failed to write cache: ${t.message}")
        }
    }

    private fun serializeMethodTarget(t: MethodTarget): JSONObject {
        return JSONObject().apply {
            put("className", t.className)
            put("methodName", t.methodName)
            put("rankingParamIndex", t.rankingParamIndex)
            val arr = JSONArray()
            t.paramTypes.forEach { arr.put(it) }
            put("paramTypes", arr)
        }
    }

    private fun parseMethodTarget(obj: JSONObject): MethodTarget {
        val arr = obj.getJSONArray("paramTypes")
        val params = buildList {
            for (i in 0 until arr.length()) {
                add(arr.getString(i))
            }
        }
        return MethodTarget(
            className = obj.getString("className"),
            methodName = obj.getString("methodName"),
            paramTypes = params,
            rankingParamIndex = obj.optInt("rankingParamIndex", -1)
        )
    }
}
