package io.github.rex25415.haiyu.schedule.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 批量学业数据操作单飞闸门（[launchBulkAcademicOp]）的纯 JVM 行为测试（D5）：
 * - 占用闸门后先 cancelHostSync()，再以 UNDISPATCHED 启动协程；
 * - 块挂起期间闸门保持占用：`beginHostSync` 的判定被拒、再次进入直接返回 false 且不启动/不重复取消；
 * - 正常结束、块抛异常、作用域取消（预先取消或运行中被取消）都必须释放闸门，之后放行。
 *
 * 生产 `beginHostSync()` 的拒绝条件就是 `HaiyuAppActions.bulkAcademicOpInFlight.get()`（见 HaiyuAppSync.kt），
 * 该源码接线由 ArchitectureGuardTest 锁定；这里用 [simulatedBeginHostSync] 镜像同一判定做行为验证。
 */
class BulkAcademicOpGateTest {

    @Before
    fun setUp() {
        HaiyuAppActions.bulkAcademicOpInFlight.set(false)
    }

    @After
    fun tearDown() {
        HaiyuAppActions.bulkAcademicOpInFlight.set(false)
    }

    /** 镜像 HaiyuSyncController.beginHostSync() 的闸门判定：占用中 → null（拒绝），否则发新 token。 */
    private fun simulatedBeginHostSync(): String? =
        if (HaiyuAppActions.bulkAcademicOpInFlight.get()) null else "token-1"

    @Test
    fun gateIsHeldWhileBlockSuspendsAndRejectsReentryAndHostSync() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var cancelCount = 0
        val releaseBlock = CompletableDeferred<Unit>()
        var blockStarted = false

        val started = launchBulkAcademicOp(scope, cancelHostSync = { cancelCount++ }) {
            blockStarted = true
            releaseBlock.await()
        }

        assertTrue("首次进入应成功占用闸门并启动", started)
        assertTrue("UNDISPATCHED 应立即进入块体", blockStarted)
        assertEquals("进入 IO/块体之前必须先取消在途同步一次", 1, cancelCount)
        assertTrue("块挂起期间闸门必须保持占用", HaiyuAppActions.bulkAcademicOpInFlight.get())
        assertNull("闸门占用期间 beginHostSync 必须被拒", simulatedBeginHostSync())

        // 占闸门时再次进入：直接拒绝，不启动协程、不重复取消同步、不动闸门
        var reentryRan = false
        val reentry = launchBulkAcademicOp(scope, cancelHostSync = { cancelCount++ }) { reentryRan = true }
        assertFalse("闸门占用期间再次进入必须返回 false", reentry)
        assertFalse("被拒的再次进入不得执行块体", reentryRan)
        assertEquals("被拒时不得重复调用 cancelHostSync", 1, cancelCount)
        assertTrue("被拒时不得释放原占用", HaiyuAppActions.bulkAcademicOpInFlight.get())

        releaseBlock.complete(Unit)
        // Dispatchers.Unconfined：complete 立即恢复续体，finally 已在返回前执行
        assertFalse("块正常结束后 finally 必须释放闸门", HaiyuAppActions.bulkAcademicOpInFlight.get())
        assertNotNull("释放后 beginHostSync 应放行", simulatedBeginHostSync())

        // 释放后再次进入放行
        var afterRan = false
        assertTrue(launchBulkAcademicOp(scope, cancelHostSync = { cancelCount++ }) { afterRan = true })
        assertTrue(afterRan)
        assertEquals(2, cancelCount)
        assertFalse(HaiyuAppActions.bulkAcademicOpInFlight.get())
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun gateIsReleasedWhenBlockThrows() {
        val failures = mutableListOf<Throwable>()
        val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, t -> failures += t }
        )
        var cancelCount = 0

        val started = launchBulkAcademicOp(scope, cancelHostSync = { cancelCount++ }) {
            assertTrue("抛异常前闸门应已占用", HaiyuAppActions.bulkAcademicOpInFlight.get())
            throw IllegalStateException("合成恢复失败")
        }

        assertTrue(started)
        assertEquals(1, cancelCount)
        assertFalse("块抛异常后 finally 必须释放闸门", HaiyuAppActions.bulkAcademicOpInFlight.get())
        assertTrue("异常应交给作用域处理器，不得被静默吞掉", failures.singleOrNull() is IllegalStateException)
        assertNotNull("异常释放后 beginHostSync 应放行", simulatedBeginHostSync())

        // 异常释放后再次进入放行
        var nextRan = false
        assertTrue(launchBulkAcademicOp(scope, cancelHostSync = { cancelCount++ }) { nextRan = true })
        assertTrue(nextRan)
        assertEquals(2, cancelCount)
        assertFalse(HaiyuAppActions.bulkAcademicOpInFlight.get())
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun gateIsReleasedWhenBlockIsCancelledMidFlight() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var cancelCount = 0
        var blockStarted = false
        val never = CompletableDeferred<Unit>()

        assertTrue(
            launchBulkAcademicOp(scope, cancelHostSync = { cancelCount++ }) {
                blockStarted = true
                never.await()
            }
        )
        assertTrue(blockStarted)
        assertTrue(HaiyuAppActions.bulkAcademicOpInFlight.get())

        // 模拟恢复 IO 期间调用方作用域被取消（如 Activity 销毁）：挂起中的协程以 CancellationException 收尾
        scope.cancel()
        assertFalse("协程被取消后 finally 必须释放闸门", HaiyuAppActions.bulkAcademicOpInFlight.get())
        assertEquals(1, cancelCount)

        val fresh = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var ran = false
        assertTrue(launchBulkAcademicOp(fresh, cancelHostSync = {}) { ran = true })
        assertTrue(ran)
        assertFalse(HaiyuAppActions.bulkAcademicOpInFlight.get())
        fresh.coroutineContext[Job]?.cancel()
    }

    @Test
    fun gateIsReleasedWhenScopeIsAlreadyCancelled() {
        val cancelledScope = CoroutineScope(SupervisorJob().apply { cancel() } + Dispatchers.Unconfined)
        var cancelCount = 0

        // UNDISPATCHED 可能在已取消的作用域上同步抛出取消异常：两种收尾方式都允许，闸门都必须释放
        runCatching {
            launchBulkAcademicOp(cancelledScope, cancelHostSync = { cancelCount++ }) {
                currentCoroutineContext().ensureActive()
                error("已取消的作用域不应执行到这里")
            }
        }

        assertEquals(1, cancelCount)
        assertFalse("已取消的作用域也不得永久占用闸门", HaiyuAppActions.bulkAcademicOpInFlight.get())
        assertNotNull("释放后 beginHostSync 应放行", simulatedBeginHostSync())

        val fresh = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var ran = false
        assertTrue(launchBulkAcademicOp(fresh, cancelHostSync = {}) { ran = true })
        assertTrue(ran)
        assertFalse(HaiyuAppActions.bulkAcademicOpInFlight.get())
        fresh.coroutineContext[Job]?.cancel()
    }

    @Test
    fun busyToastAsksUserToWait() {
        assertTrue(BULK_ACADEMIC_OP_BUSY_TOAST.contains("稍候"))
    }
}
