import net.jpountz.xxhash.XXHashFactory

object Hashing{

    private val xxHash64 = XXHashFactory.safeInstance().hash64()
    fun score(entityKey:String, nodeId:String): ULong{
        val bytes= "$entityKey:$nodeId".toByteArray(Charsets.UTF_8)
        return xxHash64
            .hash(bytes,0,bytes.size,0L)
            .toULong()
    }
}