package com.itmo.featurestore.storage

import com.google.common.hash.Hashing
import com.proto.api.Api
import com.proto.api.Api.EntityRecordRedis
import com.proto.api.Api.RedisPayload
import redis.clients.jedis.Jedis
import java.nio.charset.StandardCharsets

class RedisStorage(
    private val host: String = "localhost",
    private val port: Int = 6379
) {

    fun getPayloads(keys: List<String>): List<RedisPayload?> {
        if (keys.isEmpty()) return emptyList()

        Jedis(host, port).use { jedis ->
            val binaryKeys: Array<ByteArray> = keys
                .map { it.toByteArray() }
                .toTypedArray()

            val values: List<ByteArray?> = jedis.mget(*binaryKeys)
            println("values   $values")
            return values.map { bytes ->
                if (bytes == null) null else RedisPayload.parseFrom(bytes)
            }
        }
    }

    fun getPayloadsFeastStyle(redisKeys: List<String>): List<RedisPayload?> {
        if (redisKeys.isEmpty()) return emptyList()

        val featureNames = listOf("f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "f9", "f10")
        val hashedFields = featureNames.map { fn ->
            val raw = "feature_view:$fn"
            Hashing.murmur3_128()
                .hashString(raw, StandardCharsets.UTF_8)
                .asBytes()
        }

        Jedis(host, port).use { jedis ->
            val pipeline = jedis.pipelined()

            val futures = redisKeys.map { key ->
                pipeline.hmget(key.toByteArray(), *hashedFields.toTypedArray())
            }

            pipeline.sync()

            return futures.map { response ->
                val values: List<ByteArray?> = response.get()

                // Если все значения null — сущность не найдена
                if (values.all { it == null }) {
                    null
                } else {
                    // Собираем RedisPayload из отдельных фичей
                    val builder = RedisPayload.newBuilder()
                    for (i in featureNames.indices) {
                        val bytes = values[i]
                        if (bytes != null) {
                            val featureValue = Api.FeatureTypeSingle.parseFrom(bytes)
                            builder.putFeatures(featureNames[i], featureValue)
                        }
                    }
                    builder.build()
                }
            }
        }
    }

    fun save(record: EntityRecordRedis) {
        Jedis(host, port).use { jedis ->
            jedis.set(record.key.toByteArray(), record.value.toByteArray())
        }
    }

    fun saveAll(records: List<EntityRecordRedis>) {
        if (records.isEmpty()) return

        val featureNames = listOf("f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "f9", "f10")
        val hashedFields = featureNames.map { fn ->
            val raw = "feature_view:$fn"
            Hashing.murmur3_128()
                .hashString(raw, StandardCharsets.UTF_8)
                .asBytes()
        }

        Jedis(host, port).use { jedis ->
            val pipeline = jedis.pipelined()

            for (record in records) {
                // record.value — это сериализованный RedisPayload
                // нужно его распарсить, разложить на отдельные фичи и записать как HASH
                val payload = RedisPayload.parseFrom(record.value.toByteArray())
                val fields = mutableMapOf<ByteArray, ByteArray>()

                for (j in featureNames.indices) {
                    val featureValue = payload.featuresMap[featureNames[j]]
                    if (featureValue != null) {
                        fields[hashedFields[j]] = featureValue.toByteArray()
                    }
                }

                if (fields.isNotEmpty()) {
                    pipeline.hset(record.key.toByteArray(), fields)
                }
            }

            pipeline.sync()
        }
    }

    fun getRaw(key: String): ByteArray? {
        return Jedis(host, port).use { jedis ->
            jedis.get(key.toByteArray())
        }
    }

    fun getPayload(key: String): RedisPayload? {
        val bytes = getRaw(key) ?: return null
        return RedisPayload.parseFrom(bytes)
    }

    fun exists(key: String): Boolean {
        return Jedis(host, port).use { jedis ->
            jedis.exists(key.toByteArray())
        }
    }

    fun delete(key: String): Long {
        return Jedis(host, port).use { jedis ->
            jedis.del(key.toByteArray())
        }
    }
}