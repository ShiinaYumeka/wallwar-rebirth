package shina.wallwarRebirth.match.lobby

import net.minecraft.world.item.Item
import shina.wallwarRebirth.match.lobby.notices.updateNotice100
import shina.wallwarRebirth.match.lobby.notices.updateNotice101
import shina.wallwarRebirth.match.lobby.notices.updateNotice102
import shina.wallwarRebirth.match.lobby.notices.updateNotice110
import shina.wallwarRebirth.match.lobby.notices.updateNotice111
import shina.wallwarRebirth.match.lobby.notices.updateNotice112
import shina.wallwarRebirth.match.lobby.notices.updateNotice113
import shina.wallwarRebirth.match.lobby.notices.updateNotice114
import shina.wallwarRebirth.match.lobby.notices.updateNotice115
import shina.wallwarRebirth.match.lobby.notices.updateNotice116
import shina.wallwarRebirth.match.lobby.notices.updateNotice117
import shina.wallwarRebirth.match.lobby.notices.updateNotice120
import shina.wallwarRebirth.match.lobby.notices.updateNotice121
import shina.wallwarRebirth.match.lobby.notices.updateNotice122
import shina.wallwarRebirth.match.lobby.notices.updateNotice123

data class UpdateEntry(val item: Item, val title: String, val lore: List<String> = emptyList())

data class UpdateNotice(val version: String, val icon: Item, val entries: List<UpdateEntry>) {
    val title: String get() = "$version 更新公告"
}

object UpdateNotices {
    val all: List<UpdateNotice> = listOf(
        updateNotice100,
        updateNotice101,
        updateNotice102,
        updateNotice110,
        updateNotice111,
        updateNotice112,
        updateNotice113,
        updateNotice114,
        updateNotice115,
        updateNotice116,
        updateNotice117,
        updateNotice120,
        updateNotice121,
        updateNotice122,
        updateNotice123,
    )

    fun latestIndex(): Int = all.lastIndex
}
