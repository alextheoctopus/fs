package com.itmo.featurestore.storage.cluster

import redis.clients.jedis.Jedis
import redis.clients.jedis.exceptions.JedisConnectionException


class NodeRouter {
    val nodes = NodeConfig.getNodes()

    enum class StorageOperation {
        PUT,
        GET
    }

    //определение живых нод при создании экземпляра класса
    init {
        require(nodes.isNotEmpty()) { "No Valkey nodes configured" }
    }

    /**
     * Распределяет элементы по нодам хранилища с помощью Rendezvous Hashing.
     *
     * Для каждого ключа метод findReplicas() определяет упорядоченный список нод:
     * Primary (наибольший score), первая Replica, вторая Replica и т.д.
     *
     * Поведение зависит от операции:
     *
     * PUT — распределяет каждый элемент по всем выбранным нодам (от 1 до rf).
     *       Например, при rf = 2 элемент попадёт в два списка:
     *       Primary и первую Replica.
     *
     * GET — распределяет каждый элемент только по одной ноде уровня rf:
     *       rf = 1 — Primary;
     *       rf = 2 — первая Replica;
     *       rf = 3 — вторая Replica.
     *       Используется для последовательного чтения при отказах нод.
     *
     * Возвращает массив списков, где индекс массива соответствует индексу
     * ноды в nodes, а каждый список содержит назначенные этой ноде элементы.
     *
     * При PUT один элемент может находиться в нескольких списках.
     * При GET каждый элемент добавляется только в один список.
     *
     * Метод не проверяет доступность нод и не выполняет операции с хранилищем.
     *
     * @param items элементы для распределения
     * @param keySelector функция извлечения ключа из элемента
     * @param rf количество копий для PUT или номер уровня репликации для GET
     * @param operation тип операции (PUT или GET)
     * @return массив списков элементов, распределённых по нодам
     */
    fun <T> formStructure(
        items: List<T>,
        keySelector: (T) -> String,
        rf: Int = 1,
        operation: StorageOperation
    ): Array<MutableList<T>> {

        val distribution = Array(nodes.size) {
            mutableListOf<T>()
        }

        for (item in items) {
            val key = keySelector(item)
            val replicas = findReplicas(key, rf)

            val selectedNodes = when (operation) {
                StorageOperation.PUT -> replicas
                StorageOperation.GET -> listOf(replicas[rf - 1])
            }

            for (node in selectedNodes) {
                val indexNode = nodes.indexOf(node)
                require(indexNode >= 0)

                distribution[indexNode].add(item)
            }
        }

        return distribution
    }

    fun findReplicas(key: String, rf: Int = 2): List<StorageNode> {
        val scores = mutableListOf<Pair<StorageNode, ULong>>()//Пара - Нода, ее скор

        require(rf in 1..nodes.size)

        for (node in nodes) {
            scores.add(Pair(node, Hashing.score(key, node.id)))
        }

        //cортируем по убыванию score и берем rf самых больших

        scores.sortWith(
            compareByDescending<Pair<StorageNode, ULong>> { it.second }
                .thenByDescending { it.first.id }
        )
        //может тут проверку на жизнеспособность нод? и отдавать только живые?
        val applicants = scores.take(rf).map { it.first }

        return applicants
    }

    /**
     * пример ответа с rf=2
     *
    listOf(
    StorageNode("valkey-2", "fs-valkey-2", 6379),
    StorageNode("valkey-4", "fs-valkey-4", 6379))*/

    fun isNodeAlive(node: StorageNode): Boolean {
        return try {
            Jedis(node.host, node.port).use { jedis ->
                jedis.ping() == "PONG"
            }
        } catch (e: JedisConnectionException) {
            false
        }
    }
}

