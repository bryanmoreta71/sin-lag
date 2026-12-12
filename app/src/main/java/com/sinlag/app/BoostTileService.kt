package com.sinlag.app

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.sinlag.app.core.Optimizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Botón en los Ajustes rápidos: un toque libera RAM (y caché si Shizuku está activo). */
class BoostTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            updateTile()
        }
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching { Optimizer(applicationContext).quickBoost() }.getOrElse { "Sin Lag: error ${it.message}" }
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                updateTile()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
