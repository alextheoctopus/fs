import com.itmo.featurestore.storage.cluster.NodeConfig
import com.itmo.featurestore.storage.cluster.StorageNode


class NodeRouter {
    val nodes = NodeConfig.getNodes()

    //определение живых нод при создании экземпляра класса
    init {
        require(nodes.isNotEmpty()) { "No Valkey nodes configured" }
    }

    //При get передаем List<string> - список ключей
    //При put передаем List<EntityRecordRedis> - список записей в типе для записи в хранилище

    fun <T> formStructure(items: List<T>, keySelector: (T) -> String): Array<MutableList<T>> {
        val distribution = Array(nodes.size) { mutableListOf<T>() }

        for (item in items) {
            val key = keySelector(item)
            val winnerNode: StorageNode = findWinner(key)
            val indexNode = nodes.indexOf(winnerNode)
            distribution[indexNode].add(item)
        }
        return distribution
        /*[
            [entity:patient:101, entity:patient:103], ← valkey-1
            [],                                       ← valkey-2
            [entity:patient:102],                     ← valkey-3
            []                                        ← valkey-4
          ]*/
    }

    private fun findWinner(key: String): StorageNode {

        val selectedNode = nodes.maxBy { node ->
            Hashing.score(key, node.id)
        }// Как работает если у всех одинковые скоры получатся? Такое может быть?
        return selectedNode
    }
}

