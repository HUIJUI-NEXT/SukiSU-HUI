package com.sukisu.hui.data.repository

import com.sukisu.hui.data.model.Module
import com.sukisu.hui.data.model.ModuleUpdateInfo

interface ModuleRepository {
    suspend fun getModules(): Result<List<Module>>
    suspend fun checkUpdate(module: Module): Result<ModuleUpdateInfo>
}
