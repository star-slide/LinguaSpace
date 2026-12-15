// Modified by LinguaSpace from NestSpace (Copyright 2026 chuccp, Apache-2.0).
package com.coke.nestspace

import android.content.Context
import com.coke.nestspace.container.engine.ContainerEngine
import com.coke.nestspace.container.engine.MiniContainerEngine

object AppGraph {
    private var service: ContainerEngine? = null
    @Synchronized fun engine(context: Context): ContainerEngine =
        service ?: MiniContainerEngine(context.applicationContext).also { service = it }
}
