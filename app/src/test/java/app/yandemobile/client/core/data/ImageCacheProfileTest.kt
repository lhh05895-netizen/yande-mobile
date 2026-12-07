package app.yandemobile.client.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCacheProfileTest {

    private val mb = 1L shl 20
    private val gb = 1L shl 30

    @Test
    fun `profiles resolve to their nominal bytes when there is room`() {
        val free = 74 * gb // the device this was developed against

        assertEquals(256 * mb, ImageCacheProfile.resolveBytes(ImageCacheProfile.LIGHT, free))
        assertEquals(512 * mb, ImageCacheProfile.resolveBytes(ImageCacheProfile.BALANCED, free))
        assertEquals(1 * gb, ImageCacheProfile.resolveBytes(ImageCacheProfile.HEAVY, free))
        assertEquals(2 * gb, ImageCacheProfile.resolveBytes(ImageCacheProfile.MAXIMUM, free))
    }

    @Test
    fun `a full device shrinks the cache to half of what is free`() {
        // 600 MB free allows a 300 MB cache. Asking for 2 GB here would fill the device.
        val free = 600 * mb

        assertEquals(
            300 * mb,
            ImageCacheProfile.resolveBytes(ImageCacheProfile.MAXIMUM, free),
        )
    }

    @Test
    fun `shrinking applies to every profile that exceeds the cap`() {
        // Free space is the binding constraint, not the profile's identity: both HEAVY and
        // MAXIMUM must land on the same 300 MB here.
        val free = 600 * mb

        assertEquals(300 * mb, ImageCacheProfile.resolveBytes(ImageCacheProfile.HEAVY, free))
        assertEquals(300 * mb, ImageCacheProfile.resolveBytes(ImageCacheProfile.MAXIMUM, free))
        // 256 MB is below the cap, so it keeps its nominal value.
        assertEquals(256 * mb, ImageCacheProfile.resolveBytes(ImageCacheProfile.LIGHT, free))
    }

    @Test
    fun `the floor stops a tiny device from being left without a cache`() {
        // 40 MB free would otherwise allow a 20 MB cache, which misses on nearly every
        // request and turns every scroll into a re-download. 64 MB is kept instead.
        val free = 40 * mb

        assertEquals(
            ImageCacheProfile.MIN_FLOOR_BYTES,
            ImageCacheProfile.resolveBytes(ImageCacheProfile.BALANCED, free),
        )
    }

    @Test
    fun `an unreadable free space falls back to the nominal value`() {
        // StatFs reporting 0 says nothing about how full the disk is. Halving the cache on
        // that basis would be a worse failure than trusting the profile.
        assertEquals(
            2 * gb,
            ImageCacheProfile.resolveBytes(ImageCacheProfile.MAXIMUM, 0L),
        )
        assertEquals(
            2 * gb,
            ImageCacheProfile.resolveBytes(ImageCacheProfile.MAXIMUM, -1L),
        )
    }

    @Test
    fun `isConstrained is false when the profile applies in full`() {
        val free = 74 * gb

        ImageCacheProfile.entries.forEach { profile ->
            assertFalse(
                "${profile.name} should not be constrained with 74 GB free",
                ImageCacheProfile.isConstrained(profile, free),
            )
        }
    }

    @Test
    fun `isConstrained is true only where the cap actually binds`() {
        val free = 600 * mb

        assertFalse(ImageCacheProfile.isConstrained(ImageCacheProfile.LIGHT, free))
        assertTrue(ImageCacheProfile.isConstrained(ImageCacheProfile.BALANCED, free))
        assertTrue(ImageCacheProfile.isConstrained(ImageCacheProfile.HEAVY, free))
        assertTrue(ImageCacheProfile.isConstrained(ImageCacheProfile.MAXIMUM, free))
    }

    @Test
    fun `isConstrained is false when free space cannot be read`() {
        // Otherwise the row would claim "limited by storage" on every device whose StatFs
        // failed, while showing the full nominal figure beside it.
        assertFalse(ImageCacheProfile.isConstrained(ImageCacheProfile.MAXIMUM, 0L))
    }

    @Test
    fun `legacy profile names fall back to the default`() {
        // These are what an earlier build wrote. None exist in this enum any more; a cache
        // ceiling is not user data, so returning to the default costs nothing.
        listOf("ONE_GB", "THREE_GB", "FIVE_GB", "TEN_GB", "UNLIMITED").forEach { legacy ->
            assertEquals(
                "legacy name $legacy should fall back to the default",
                ImageCacheProfile.DEFAULT,
                ImageCacheProfile.fromStorage(legacy),
            )
        }
    }

    @Test
    fun `unknown or missing storage falls back to the default`() {
        assertEquals(ImageCacheProfile.DEFAULT, ImageCacheProfile.fromStorage(null))
        assertEquals(ImageCacheProfile.DEFAULT, ImageCacheProfile.fromStorage("garbage"))
        assertEquals(ImageCacheProfile.DEFAULT, ImageCacheProfile.fromStorage(""))
    }

    @Test
    fun `every profile round-trips through storage`() {
        ImageCacheProfile.entries.forEach { profile ->
            assertEquals(profile, ImageCacheProfile.fromStorage(profile.name))
        }
    }

    @Test
    fun `the ladder ascends`() {
        // The picker presents these in declaration order, so a value out of sequence would
        // read as a mistake to anyone comparing the rows.
        val sizes = ImageCacheProfile.entries.map { it.fixedBytes }

        assertEquals(sizes.sorted(), sizes)
    }

    @Test
    fun `labels and details exist for every profile`() {
        // The picker renders both for every entry, so a missing branch shows up as an empty
        // row rather than as a compile error.
        ImageCacheProfile.entries.forEach { profile ->
            assertTrue(ImageCacheProfile.label(profile).isNotBlank())
            assertTrue(ImageCacheProfile.detail(profile).isNotBlank())
        }
    }
}
