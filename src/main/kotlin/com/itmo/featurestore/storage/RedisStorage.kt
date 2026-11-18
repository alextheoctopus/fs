package com.itmo.featurestore.storage

import NodeRouter
import com.itmo.featurestore.storage.cluster.NodeConfig
import com.proto.api.Api.EntityRecordRedis
import com.proto.api.Api.RedisPayload
import redis.clients.jedis.Jedis

typealias RecordsByNode = Array<MutableList<EntityRecordRedis>>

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

            return values.map { bytes ->
                if (bytes == null) null else RedisPayload.parseFrom(bytes)
            }
        }
    }

    fun getPayloadsD(keys: List<String>): List<RedisPayload?> {// функция распределенная - на конце Distributed
        //в функцию роутера мы передаем найденные порты и ключи
        val router = NodeRouter()

        //роутер возвращает легковесную структуру, которая будет отражать связь между ключами и нодами
        val keysByNodes =
            router.formStructure(keys) { it } //Приводим название ключа к формату хранилища

        //сопоставляем каждый ключ с найденным значением
        val payloadByKey = mutableMapOf<String, RedisPayload?>()

        // mget по каждой ноде открываем соединение и получаем данные
        val nodes = router.nodes
        for ((index, nodeKeys) in keysByNodes.withIndex()) {

            if (nodeKeys.isEmpty()) continue

            Jedis(nodes[index].host, nodes[index].port).use { jedis ->
                val binaryKeys: Array<ByteArray> = nodeKeys
                    .map { it.toByteArray() }
                    .toTypedArray()
                val values = jedis.mget(*binaryKeys)
                //формируем такую структуру payloadsByKey = {
                //    patient:3 → payload3,
                //    patient:1 → payload1,
                //}
                for (i in nodeKeys.indices) {
                    val bytes = values[i]

                    payloadByKey[nodeKeys[i]] =
                        bytes?.let { RedisPayload.parseFrom(it) }
                }
            }
        }
        //возвращаем данные в запрошенном порядке (т.к. ключи перемешались по нодам)
        return keys.map { key -> payloadByKey[key] }
    }

    fun save(record: EntityRecordRedis) {
        Jedis(host, port).use { jedis ->
            jedis.set(record.key.toByteArray(), record.value.toByteArray())
        }
    }

    fun saveAll(recordsByNode: RecordsByNode) {
        val nodes = NodeConfig.getNodes()

        require(recordsByNode.size == nodes.size)

        for ((nodeIndex, nodeRecords) in recordsByNode.withIndex()) {
            //Если Rendezvous Hashing не назначил конкретной ноде ни одной записи, незачем открывать соединение с ней.
            if (nodeRecords.isEmpty()) continue
            val node = nodes[nodeIndex]
            Jedis(node.host, node.port).use { jedis ->
                val pipeline = jedis.pipelined()
                for (record in nodeRecords) {
                    pipeline.set(
                        record.key.toByteArray(Charsets.UTF_8),
                        record.value.toByteArray()
                    )
                }
                pipeline.sync()
            }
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