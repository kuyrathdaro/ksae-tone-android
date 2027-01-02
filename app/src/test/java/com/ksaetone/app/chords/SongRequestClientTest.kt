package com.ksaetone.app.chords

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongRequestClientTest {

    @Test
    fun `parses daily quota response`() {
        val json = """{
            "unlimited": false,
            "role": "guest",
            "analyze": {"limit": 10, "used": 3, "remaining": 7, "resets_at": "2027-01-03T00:00:00Z"},
            "wish": {"limit": 5, "used": 1, "remaining": 4, "resets_at": "2027-01-03T00:00:00Z"}
        }"""
        val quota = parseQuotaResponse(json)
        assertFalse(quota.unlimited)
        assertEquals(QuotaBucket(10, 3, 7, "2027-01-03T00:00:00Z"), quota.analyze)
        assertEquals(QuotaBucket(5, 1, 4, "2027-01-03T00:00:00Z"), quota.wish)

        val unlimited = parseQuotaResponse("""{"unlimited": true}""")
        assertTrue(unlimited.unlimited)
    }

    @Test
    fun `parses public wishes and created wish response`() {
        val listJson = """{
            "wishes": [
                {
                    "id": 7,
                    "song_title": "Sinn Sisamouth Medley",
                    "artist": "Sinn Sisamouth",
                    "source_url": "",
                    "notes": "Acoustic chords please",
                    "language": "km",
                    "requester_name": "Daro",
                    "status": "approved",
                    "moderator_note": "Queued for review",
                    "created_at": "2027-01-02T00:00:00Z"
                }
            ]
        }"""
        val wishes = parsePublicWishesResponse(listJson)
        assertEquals(1, wishes.size)
        assertEquals("Sinn Sisamouth Medley", wishes[0].songTitle)
        assertEquals("approved", wishes[0].status)
        assertEquals("Queued for review", wishes[0].moderatorNote)

        val createdJson = """{
            "wish": {"id": 8, "song_title": "Moonlight", "artist": "Artist", "status": "pending"},
            "quota": {"limit": 5, "used": 2, "remaining": 3, "resets_at": "2027-01-03T00:00:00Z"}
        }"""
        val (wish, bucket) = parseCreatedWishResponse(createdJson)
        assertEquals(8, wish.id)
        assertEquals("Moonlight", wish.songTitle)
        assertEquals(3, bucket?.remaining)
    }

    @Test
    fun `builds wish request JSON with normalized language`() {
        val enBody = JSONObject(
            buildWishRequestBody(" Song ", " Artist ", " https://example.com ", " Notes ", "en-US", " Alex ")
        )
        assertEquals("Song", enBody.getString("song_title"))
        assertEquals("en", enBody.getString("language"))

        val kmBody = JSONObject(
            buildWishRequestBody("បទភ្លេង", "", "", "", "km-KH", "")
        )
        assertEquals("km", kmBody.getString("language"))
    }
}
