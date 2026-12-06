package com.yingwang.chinesechess

import com.yingwang.chinesechess.online.RoomExit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leaving an online room (OnlineSession.leave, RoomExit): a finished room is cleared away only
 * when the friend has left it too, marked by a seat with no `connected`. A friend who is only
 * offline (connected false: the app in the background, the network gone) used to have the room
 * deleted under them, and came back to neither the last move nor the result.
 */
class RoomExitTest {

    @Test
    fun aSeatWithoutConnectedHasLeft() {
        assertTrue(RoomExit.seatLeft(seated = true, hasConnected = false))
        // Online or offline, the seat still has `connected`: not left.
        assertFalse(RoomExit.seatLeft(seated = true, hasConnected = true))
        // Nobody in the seat: nobody to have left.
        assertFalse(RoomExit.seatLeft(seated = false, hasConnected = false))
    }

    @Test
    fun aFinishedRoomGoesOnlyWhenTheFriendHasLeftToo() {
        assertTrue(RoomExit.deletesRoom(opponentJoined = true, roomFinished = true, opponentLeft = true))
        // The friend is offline, not gone: the room stays for them to see how it ended.
        assertFalse(RoomExit.deletesRoom(opponentJoined = true, roomFinished = true, opponentLeft = false))
    }

    @Test
    fun aGameStillOnIsNeverDeleted() {
        // Leaving it resigns; the room stays for the friend to see the result.
        assertFalse(RoomExit.deletesRoom(opponentJoined = true, roomFinished = false, opponentLeft = true))
        assertFalse(RoomExit.deletesRoom(opponentJoined = true, roomFinished = false, opponentLeft = false))
    }

    @Test
    fun aRoomNobodyJoinedIsDeleted() {
        assertTrue(RoomExit.deletesRoom(opponentJoined = false, roomFinished = false, opponentLeft = false))
        assertTrue(RoomExit.deletesRoom(opponentJoined = false, roomFinished = true, opponentLeft = false))
    }
}
