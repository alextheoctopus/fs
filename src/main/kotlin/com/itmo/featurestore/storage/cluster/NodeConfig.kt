package com.itmo.featurestore.storage.cluster



object NodeConfig{
    fun getNodes():List<StorageNode>{
        val count = System.getenv("VALKEY_NODE_COUNT")
            ?.toIntOrNull()
            ?: error("Invalid VALKEY_NODE_COUNT.NODE_COUNT not defined")

        require(count>0)
        val prefix= System.getenv("VALKEY_NODE_PREFIX")
        ?: error("Invalid VALKEY_NODE_PREFIX.")
        return (1..count).map{index->
            StorageNode(
                id = "valkey-$index",
                host="$prefix$index",
                port = 6379
            )
        }
    }
}