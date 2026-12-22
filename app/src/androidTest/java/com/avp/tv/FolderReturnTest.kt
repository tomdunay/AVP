package com.avp.tv

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.ui.MainViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*

class FolderReturnTest {
    // Opt-in read-only integration test. Supply the URI of a nonempty guest SMB folder.
    @Test fun backThenRefresh() {
        val target = InstrumentationRegistry.getArguments().getString("folder")
        Assume.assumeTrue(target != null)
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AvpApplication
        Assume.assumeTrue(app.packageName.endsWith(".lab"))
        val uri = Uri.parse(requireNotNull(target))
        require(uri.scheme == "smb" && uri.userInfo == null && uri.pathSegments.size >= 3)
        val server = NetworkServer(name = "Test", protocol = NetworkProtocol.SMB, host = requireNotNull(uri.host))
        runBlocking {
            val vm = withContext(Dispatchers.Main) { MainViewModel(app) }
            suspend fun verify(depth: Int) {
                val path = uri.pathSegments.take(depth).joinToString("/")
                val state = withTimeout(60000) {
                    vm.browserState.first { it.currentPath == path && !it.isLoading && !it.isRefreshing &&
                        (it.visibleItems.isNotEmpty() || it.errorMessage != null) }
                }
                Assert.assertNull(state.errorMessage)
                Assert.assertTrue(state.visibleItems.isNotEmpty())
            }
            val depth = uri.pathSegments.size
            withContext(Dispatchers.Main) { vm.openServer(server, uri.pathSegments.takeLast(2).joinToString("/"), target) }
            verify(depth)
            withContext(Dispatchers.Main) { Assert.assertTrue(vm.navigateUp()) }
            verify(depth - 1)
            withContext(Dispatchers.Main) { vm.refreshCurrentDirectory() }
            verify(depth - 1)
            withContext(Dispatchers.Main) { Assert.assertTrue(vm.navigateUp()) }
            verify(depth - 2)
        }
    }
}
