package com.itmo.featurestore.storage

import com.itmo.featurestore.storage.cluster.NodeRouter
import com.itmo.featurestore.storage.cluster.NodeConfig
import com.itmo.featurestore.storage.cluster.StorageNode
import com.proto.api.Api
import com.proto.api.Api.EntityRecordRedis
import com.proto.api.Api.RedisPayload
import redis.clients.jedis.Jedis
import redis.clients.jedis.exceptions.JedisConnectionException

typealias RecordsByNode = Array<MutableList<EntityRecordRedis>>

data class DistributedGetResult(
    val payloads: List<RedisPayload?>,
    val unavailableKeys: List<String>
)

class RedisStorage(
    private val host: String = "localhost",
    private val port: Int = 6379,

    ) {
    private val rfLimit: Int = NodeConfig.getReplicationFactor()

    data class DistributedGetResult(
        val payloads: List<RedisPayload?>,
        val unavailableKeys: List<String>
    )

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

    /** TODO: добавить рекурсию вызовов, т.к. реплик может быть больше, чем 2
     *  TODO: добавить возможность выбирать replication factor при запуске
     *  TODO: добавить cлучай при отказе всех главных нод и реплик и формирование ответа с unavailable_nodes */
    fun getPayloadsD(keys: List<String>): DistributedGetResult {// функция распределенная - на конце Distributed
        val router = NodeRouter()

//        // ВРЕМЕННО: проверяем расположение Primary и Replica
//        val replicas = router.findReplicas("patient148", 2)
//
//        println("Primary: ${replicas[0].id}")
//        println("Replica: ${replicas[1].id}")

        val unavailableKeys = mutableListOf<String>()

        val keysByPrimaryNodes =
            router.formStructure(
                keys,
                { it },
                1,
                NodeRouter.StorageOperation.GET
            )  //Приводим название ключа к формату хранилища
        val payloadByKey = mutableMapOf<String, RedisPayload?>()

        val nodes = router.nodes

        goTroughNodes(keysByPrimaryNodes, payloadByKey, nodes, router, 1, unavailableKeys)
        return DistributedGetResult(
            payloads = keys.map { key -> payloadByKey[key] },
            unavailableKeys = unavailableKeys
        )
    }


    private fun goTroughNodes(
        keysByNodes: Array<MutableList<String>>,
        payloadByKey: MutableMap<String, RedisPayload?>,
        nodes: List<StorageNode>,
        router: NodeRouter,
        rfLocal: Int, unavailableKeys: MutableList<String>
    ) {
        val failedKeys = mutableListOf<String>()
        println("Current replication level: $rfLocal")
        println("Keys by nodes: ${keysByNodes.contentToString()}")
        for ((index, nodeKeys) in keysByNodes.withIndex()) {
            if (nodeKeys.isEmpty()) continue
            try {
                val values = readBatch(nodes[index], nodeKeys)
                println("$nodeKeys    |     $values")

                for (i in nodeKeys.indices) {
                    val bytes = values[i]
                    val key = nodeKeys[i]

                    if (bytes != null) {
                        // Ключ найден — сохраняем значение
                        payloadByKey[key] = RedisPayload.parseFrom(bytes)
                    } else {
                        // Ключ отсутствует на ноде — проверим следующую реплику
                        failedKeys.add(key)
                    }
                    println("Key: $key, found: ${bytes != null}")
                }
            } catch (e: JedisConnectionException) {//если не получилось произвести запрос к ноде - она недоступна (Могут быть другие причины?)
                println("Primary ${nodes[index].id} is unavailable")
                failedKeys.addAll(nodeKeys)
            }
        }//прошли по всем нодам, извлекли данные по ключам и записали в payloadByKey. Неответившие ключи собрали в список unavailableKeys

        if (rfLocal < rfLimit && failedKeys.isNotEmpty()) {//Если у нас есть несобранные ключи и мы можем посмотреть ключи с реплик, вызываем функцию еще раз
            val nextRfLocal = rfLocal + 1
            val keysByReplicaNodes =
                router.formStructure(failedKeys, { it }, nextRfLocal, NodeRouter.StorageOperation.GET)
            goTroughNodes(keysByReplicaNodes, payloadByKey, nodes, router, nextRfLocal, unavailableKeys)
        } else {
            for (key in failedKeys) {
                payloadByKey[key] = null
                unavailableKeys.add(key)
            }
        }

    }


    private fun readBatch(
        node: StorageNode,
        keys: List<String>
    ): List<ByteArray?> {

        Jedis(node.host, node.port).use { jedis ->

            val binaryKeys = keys
                .map { it.toByteArray(Charsets.UTF_8) }
                .toTypedArray()

            return jedis.mget(*binaryKeys)
        }
    }

    fun save(record: EntityRecordRedis) {
        Jedis(host, port).use { jedis ->
            jedis.set(record.key.toByteArray(), record.value.toByteArray())
        }
    }

    fun saveAll(recordsByNode: RecordsByNode): List<String> {
        val nodes = NodeConfig.getNodes()
        val unwrittenKeys = mutableSetOf<String>()
        val writtenKeys = mutableSetOf<String>()

        require(recordsByNode.size == nodes.size)

        for ((nodeIndex, nodeRecords) in recordsByNode.withIndex()) {
//Если Rendezvous Hashing не назначил конкретной ноде ни одной записи, незачем открывать соединение с ней.
            if (nodeRecords.isEmpty()) continue
            val node = nodes[nodeIndex]
            try {
                jedisPut(node, nodeRecords)
                // Запись на эту ноду завершилась успешно
                for (record in nodeRecords) {
                    writtenKeys.add(record.key)
                }
            } catch (e: JedisConnectionException) {
                // Запись на эту ноду не подтверждена
                for (record in nodeRecords) {
                    unwrittenKeys.add(record.key)
                }
            }
        }
        //отфильтровать unwritten по written и оставить только те, которые не записались вообще ни на одну ноду?
        unwrittenKeys.removeAll(writtenKeys)

        return unwrittenKeys.toList()
    }

    fun jedisPut(node: StorageNode, nodeRecords: MutableList<EntityRecordRedis>) {
        Jedis(node.host, node.port).use { jedis ->
            val pipeline = jedis.pipelined()
            for (record in nodeRecords) {
                /**TODO: Может заменить на mset?*/
                pipeline.set(
                    record.key.toByteArray(Charsets.UTF_8),
                    record.value.toByteArray()
                )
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