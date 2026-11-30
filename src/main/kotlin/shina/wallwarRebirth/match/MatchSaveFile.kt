package shina.wallwarRebirth.match

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import org.slf4j.LoggerFactory
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal object MatchSaveFile {
    private val logger = LoggerFactory.getLogger(MatchSaveFile::class.java)

    fun write(path: Path, tag: CompoundTag) {
        Files.createDirectories(path.parent)
        replace(path) { temporary ->
            NbtIo.writeCompressed(tag, temporary)
            if (Files.exists(path)) {
                replace(backup(path)) { Files.copy(path, it, StandardCopyOption.REPLACE_EXISTING) }
            }
        }
    }

    fun read(path: Path): CompoundTag? {
        val backup = backup(path)
        if (!Files.exists(path) && !Files.exists(backup)) return null
        try {
            return NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap())
        } catch (error: Exception) {
            if (!Files.exists(backup)) throw error
            val recovered = try {
                NbtIo.readCompressed(backup, NbtAccounter.unlimitedHeap())
            } catch (backupError: Exception) {
                error.addSuppressed(backupError)
                throw error
            }
            replace(path) { Files.copy(backup, it, StandardCopyOption.REPLACE_EXISTING) }
            logger.warn("对局存档无法读取，已从备份恢复", error)
            return recovered
        }
    }

    private fun backup(path: Path): Path = path.resolveSibling("${path.fileName}.bak")

    private inline fun replace(path: Path, write: (Path) -> Unit) {
        val temporary = Files.createTempFile(path.parent, path.fileName.toString(), ".tmp")
        try {
            write(temporary)
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}
