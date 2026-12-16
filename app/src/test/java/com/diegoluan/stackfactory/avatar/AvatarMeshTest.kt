package com.diegoluan.stackfactory.avatar
import org.junit.Assert.*
import org.junit.Test
class AvatarMeshTest {
    @Test fun allCatalogVariantsRotateWithoutInvalidGeometry() {
        val base=AvatarSlot.entries.associateWith(AvatarCatalog::default)
        for(item in AvatarCatalog.items) {
            val mesh=AvatarMesh.build(base + (item.slot to item))
            assertTrue(mesh.size in 60..360)
            for(yaw in 0 until 360 step 15) {
                val faces=AvatarMesh.project(mesh,yaw.toFloat())
                assertTrue(faces.isNotEmpty())
                assertTrue(faces.zipWithNext().all { (a,b)->a.depth<=b.depth })
                assertTrue(faces.all { it.light in .42f..1f && it.vertices.all { v -> v.x.isFinite() && v.y.isFinite() && v.z.isFinite() } })
            }
        }
    }
    @Test fun rotationAndEquipmentAreDeterministic() {
        val base=AvatarSlot.entries.associateWith(AvatarCatalog::default)
        val mesh=AvatarMesh.build(base)
        assertEquals(AvatarMesh.project(mesh,0f),AvatarMesh.project(mesh,360f))
        assertEquals(AvatarMesh.project(mesh,-45f),AvatarMesh.project(mesh,315f))
        assertNotEquals(AvatarMesh.project(mesh,0f),AvatarMesh.project(mesh,90f))
        for(item in AvatarCatalog.items.filter { it.slot!=AvatarSlot.SCENE && it.id!=base[it.slot]?.id }) {
            assertNotEquals(item.id,mesh,AvatarMesh.build(base+(item.slot to item)))
        }
    }
}
