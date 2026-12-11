package com.example.swallkickers

import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback,
    Choreographer.FrameCallback {

    private val soundManager = SoundManager()
    private val prefs = context.getSharedPreferences("swallkickers_prefs", Context.MODE_PRIVATE)
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        manager.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    private enum class GameState {
        MENU, PLAYING, PAUSED, GAME_OVER
    }

    private var gameState = GameState.MENU
    private var isLoopRunning = false
    private var lastFrameTimeNanos = 0L

    private var isStylusHovering = false
    private var lastStylusHoverTimeMs = 0L
    private var wasHoverButtonPressed = false

    private var screenW = 1080f
    private var screenH = 2400f
    private val density = resources.displayMetrics.density

    private var score = 0
    private var highScore = prefs.getInt("high_score", 0)
    private var startY = 0f
    private var highestY = 0f
    private var gameOverTimestampMs = 0L

    private var cameraY = 0f
    private var screenShakeTime = 0f
    private var screenShakeMagnitude = 0f

    private class Player {
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var size = 64f
        var rotation = 0f
        var angularVelocity = 0f
        var scaleX = 1f
        var scaleY = 1f

        var attachedWall: WallSegment? = null
        var attachedSide = 0
        var lastWallSide = -1
        var airJumpsLeft = 1
        var isFlipping = false
        var eyeLookX = 1f
        var eyeLookY = 0f
    }

    private val player = Player()

    private enum class WallType {
        NORMAL,
        SPIKE,
        SPRING,
        CRUMBLE,
        MOVING
    }

    private data class WallSegment(
        var x: Float,
        var y: Float,
        val width: Float,
        val height: Float,
        val side: Int,
        val type: WallType,
        var crumbleTimer: Float = -1f,
        var isBroken: Boolean = false,
        val baseX: Float = x,
        var movePhase: Float = 0f
    )

    private val walls = mutableListOf<WallSegment>()
    private var nextWallGenY = 0f
    private var lastLeftWallTop = 0f
    private var lastRightWallTop = 0f

    private data class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var alpha: Float,
        var life: Float,
        var maxLife: Float,
        val color: Int
    )

    private val particles = mutableListOf<Particle>()
    private var slideParticleTimer = 0f

    private var accentColor = Color.parseColor("#3E91FF")
    private val bgColor = Color.parseColor("#000000")
    private val cardColor = Color.parseColor("#1C1C1E")
    private val cardStrokeColor = Color.parseColor("#2C2C2E")
    private val wallNormalColor = Color.parseColor("#E5E5EA")
    private val wallSpikeColor = Color.parseColor("#FF453A")
    private val wallSpringColor = Color.parseColor("#00E5FF")
    private val wallCrumbleColor = Color.parseColor("#FF9F0A")
    private val wallMovingColor = Color.parseColor("#BF5AF2")

    private val bgPaint = Paint().apply { color = bgColor }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#101012")
        strokeWidth = 2f
    }
    private val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spikePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = wallSpikeColor
        style = Paint.Style.FILL
    }
    private val playerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eyeWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val eyePupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111111") }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val scoreBgTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22FFFFFF")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
    }

    private val titleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private val bodyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EBEBF5")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cardColor
        style = Paint.Style.FILL
    }

    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cardStrokeColor
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val pauseBtnRect = RectF()
    private val soundBtnRect = RectF()
    private val actionCardRect = RectF()

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                accentColor = context.getColor(android.R.color.system_accent1_400)
            } catch (_: Exception) {
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenW = width.toFloat().coerceAtLeast(720f)
        screenH = height.toFloat().coerceAtLeast(1280f)
        setupUiLayout()
        resetGameToMenu()
        resumeGameLoop()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        setupUiLayout()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        pauseGameLoop()
    }

    fun resumeGameLoop() {
        if (!isLoopRunning) {
            isLoopRunning = true
            lastFrameTimeNanos = System.nanoTime()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun pauseGameLoop() {
        isLoopRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
        if (gameState == GameState.PLAYING) {
            gameState = GameState.PAUSED
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isLoopRunning) return

        val rawDt = (frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f
        lastFrameTimeNanos = frameTimeNanos
        val dt = rawDt.coerceIn(0.001f, 0.033f)

        update(dt)
        render()

        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun setupUiLayout() {
        val margin = 20f * density
        val btnSize = 48f * density
        val topOffset = 44f * density

        pauseBtnRect.set(screenW - margin - btnSize, topOffset, screenW - margin, topOffset + btnSize)
        soundBtnRect.set(margin, topOffset, margin + btnSize, topOffset + btnSize)

        scoreBgTextPaint.textSize = screenW * 0.34f
        titleTextPaint.textSize = 34f * density
        bodyTextPaint.textSize = 16f * density
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val isStylus = event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER

        if (isStylus) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER,
                MotionEvent.ACTION_HOVER_MOVE -> {
                    isStylusHovering = true
                    lastStylusHoverTimeMs = System.currentTimeMillis()

                    val isButtonDown = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                    if (isButtonDown && !wasHoverButtonPressed) {
                        wasHoverButtonPressed = true
                        onStylusActionTriggered()
                    } else if (!isButtonDown) {
                        wasHoverButtonPressed = false
                    }
                    return true
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    isStylusHovering = false
                    wasHoverButtonPressed = false
                    return true
                }
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val isStylus = event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        if (event.action == MotionEvent.ACTION_BUTTON_PRESS &&
            (event.actionButton == MotionEvent.BUTTON_STYLUS_PRIMARY || isStylus)
        ) {
            isStylusHovering = true
            lastStylusHoverTimeMs = System.currentTimeMillis()
            onStylusActionTriggered()
            return true
        }
        if (event.action == MotionEvent.ACTION_BUTTON_RELEASE) {
            wasHoverButtonPressed = false
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val isStylus = event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS

        if (isStylus && (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN ||
                event.actionMasked == MotionEvent.ACTION_MOVE
            ) {
                if (!wasHoverButtonPressed) {
                    wasHoverButtonPressed = true
                    onStylusActionTriggered()
                }
            }
            return true
        }

        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            wasHoverButtonPressed = false
            val tx = event.x
            val ty = event.y

            if (gameState == GameState.PLAYING || gameState == GameState.PAUSED) {
                if (pauseBtnRect.contains(tx, ty)) {
                    togglePause()
                    return true
                }
                if (soundBtnRect.contains(tx, ty)) {
                    soundManager.isMuted = !soundManager.isMuted
                    triggerHaptic(15, 80)
                    return true
                }
            }

            if (isStylus || actionCardRect.contains(tx, ty)) {
                onStylusActionTriggered()
                return true
            }
        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
            wasHoverButtonPressed = false
        }

        return true
    }

    fun onStylusActionTriggered() {
        when (gameState) {
            GameState.MENU -> {
                startNewGame()
            }
            GameState.PLAYING -> {
                performPlayerJump()
            }
            GameState.PAUSED -> {
                gameState = GameState.PLAYING
                lastFrameTimeNanos = System.nanoTime()
                triggerHaptic(20, 100)
            }
            GameState.GAME_OVER -> {
                if (System.currentTimeMillis() - gameOverTimestampMs >= 500L) {
                    startNewGame()
                }
            }
        }
    }

    private fun togglePause() {
        if (gameState == GameState.PLAYING) {
            gameState = GameState.PAUSED
            triggerHaptic(15, 90)
        } else if (gameState == GameState.PAUSED) {
            gameState = GameState.PLAYING
            lastFrameTimeNanos = System.nanoTime()
            triggerHaptic(15, 90)
        }
    }

    private fun triggerHaptic(durationMs: Long, amplitude: Int) {
        try {
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255))
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun resetGameToMenu() {
        gameState = GameState.MENU
        initWorldEntities()
    }

    private fun startNewGame() {
        initWorldEntities()
        gameState = GameState.PLAYING
        performPlayerJump()
    }

    private fun initWorldEntities() {
        walls.clear()
        particles.clear()
        score = 0
        screenShakeTime = 0f

        val wallThickness = screenW * 0.085f
        val corridorMargin = screenW * 0.08f
        val leftWallX = corridorMargin
        val rightWallX = screenW - corridorMargin - wallThickness

        player.size = screenW * 0.068f
        player.rotation = 0f
        player.angularVelocity = 0f
        player.scaleX = 1f
        player.scaleY = 1f
        player.airJumpsLeft = 1
        player.isFlipping = false

        val startBottomY = screenH * 0.85f
        val startTopY = screenH * 0.15f
        val leftStartWall = WallSegment(
            x = leftWallX,
            y = startTopY,
            width = wallThickness,
            height = startBottomY - startTopY,
            side = -1,
            type = WallType.NORMAL
        )
        val rightStartWall = WallSegment(
            x = rightWallX,
            y = startTopY - screenH * 0.15f,
            width = wallThickness,
            height = startBottomY - (startTopY - screenH * 0.15f),
            side = 1,
            type = WallType.NORMAL
        )

        walls.add(leftStartWall)
        walls.add(rightStartWall)

        player.x = leftStartWall.x + leftStartWall.width + player.size * 0.5f
        player.y = screenH * 0.62f
        player.vx = 0f
        player.vy = 0f
        player.attachedWall = leftStartWall
        player.attachedSide = -1
        player.lastWallSide = -1
        player.eyeLookX = 1f

        startY = player.y
        highestY = player.y
        cameraY = 0f

        lastLeftWallTop = leftStartWall.y
        lastRightWallTop = rightStartWall.y
        nextWallGenY = min(lastLeftWallTop, lastRightWallTop)

        generateWallsUpTo(cameraY - screenH * 2f)
    }

    private fun performPlayerJump() {
        val wallJumpVx = screenW * 1.38f
        val wallJumpVy = -screenH * 0.68f
        val doubleJumpVy = -screenH * 0.62f

        val wall = player.attachedWall
        if (wall != null && !wall.isBroken) {
            val jumpDir = -player.attachedSide
            val isSpring = wall.type == WallType.SPRING

            player.vx = jumpDir * wallJumpVx
            player.vy = if (isSpring) wallJumpVy * 1.42f else wallJumpVy
            player.lastWallSide = player.attachedSide
            player.attachedWall = null
            player.attachedSide = 0
            player.airJumpsLeft = 1
            player.isFlipping = true
            player.angularVelocity = jumpDir * 760f
            player.eyeLookX = jumpDir.toFloat()

            player.scaleX = 0.72f
            player.scaleY = 1.32f

            spawnBurstParticles(
                x = player.x - jumpDir * (player.size * 0.5f),
                y = player.y,
                count = if (isSpring) 22 else 12,
                color = if (isSpring) wallSpringColor else accentColor
            )

            if (isSpring) {
                soundManager.playSpring()
                triggerHaptic(35, 220)
                triggerScreenShake(0.12f, 8f)
            } else {
                soundManager.playJump()
                triggerHaptic(22, 130)
            }
        } else if (player.airJumpsLeft > 0) {
            player.airJumpsLeft = 0
            val returnDir = if (player.lastWallSide != 0) player.lastWallSide else -sign(player.vx).toInt()
            val targetDir = if (returnDir == 0) 1 else returnDir

            player.vx = targetDir * (wallJumpVx * 0.92f)
            player.vy = doubleJumpVy
            player.isFlipping = true
            player.angularVelocity = targetDir * 980f
            player.eyeLookX = targetDir.toFloat()

            player.scaleX = 1.3f
            player.scaleY = 0.74f

            spawnBurstParticles(
                x = player.x,
                y = player.y + player.size * 0.4f,
                count = 16,
                color = Color.WHITE
            )

            soundManager.playFlip()
            triggerHaptic(28, 170)
        }
    }

    private fun update(dt: Float) {
        if (isStylusHovering && System.currentTimeMillis() - lastStylusHoverTimeMs > 350L) {
            isStylusHovering = false
        }

        if (screenShakeTime > 0f) {
            screenShakeTime = (screenShakeTime - dt).coerceAtLeast(0f)
        }

        updateParticles(dt)

        if (gameState != GameState.PLAYING) {
            if (gameState == GameState.MENU) {
                val pulse = sin(System.nanoTime() / 250_000_000.0).toFloat()
                player.scaleX = 1f + pulse * 0.04f
                player.scaleY = 1f - pulse * 0.04f
            }
            return
        }

        player.scaleX += (1f - player.scaleX) * min(1f, dt * 14f)
        player.scaleY += (1f - player.scaleY) * min(1f, dt * 14f)

        updateWalls(dt)

        val gravity = screenH * 1.95f
        val maxSlideSpeed = screenH * 0.16f

        val attached = player.attachedWall
        if (attached != null && !attached.isBroken) {
            player.vx = 0f
            player.vy = maxSlideSpeed
            player.y += player.vy * dt

            player.x = if (attached.side == -1) {
                attached.x + attached.width + player.size * 0.5f
            } else {
                attached.x - player.size * 0.5f
            }

            player.rotation = 0f
            player.angularVelocity = 0f
            player.isFlipping = false
            player.eyeLookY = 0.4f

            slideParticleTimer += dt
            if (slideParticleTimer >= 0.045f) {
                slideParticleTimer = 0f
                val dustX = if (attached.side == -1) attached.x + attached.width else attached.x
                particles.add(
                    Particle(
                        x = dustX,
                        y = player.y + player.size * 0.35f,
                        vx = -attached.side * Random.nextFloat() * 60f,
                        vy = -Random.nextFloat() * 80f,
                        size = Random.nextFloat() * 6f + 4f,
                        alpha = 0.8f,
                        life = 0f,
                        maxLife = 0.35f,
                        color = Color.LTGRAY
                    )
                )
            }

            val wallBottom = attached.y + attached.height
            if (player.y - player.size * 0.4f > wallBottom) {
                player.attachedWall = null
                player.attachedSide = 0
                player.airJumpsLeft = 1
            }
        } else {
            player.attachedWall = null
            player.attachedSide = 0
            player.vy += gravity * dt
            player.x += player.vx * dt
            player.y += player.vy * dt
            player.eyeLookY = if (player.vy < 0) -0.35f else 0.35f

            if (player.isFlipping) {
                player.rotation += player.angularVelocity * dt
                if (abs(player.rotation) >= 360f) {
                    player.rotation %= 360f
                }
            }

            checkWallCollisions()
        }

        if (player.y < highestY) {
            highestY = player.y
            val newScore = ((startY - highestY) / (screenH * 0.07f)).toInt()
            if (newScore > score) {
                score = newScore
                if (score > highScore) {
                    highScore = score
                }
            }
        }

        val targetCameraY = player.y - screenH * 0.56f
        if (targetCameraY < cameraY) {
            cameraY += (targetCameraY - cameraY) * min(1f, dt * 10f)
        }

        if (cameraY - screenH * 1.5f < nextWallGenY) {
            generateWallsUpTo(cameraY - screenH * 2.2f)
        }

        val despawnY = cameraY + screenH * 1.4f
        walls.removeAll { it.y > despawnY }

        if (player.y - player.size > cameraY + screenH) {
            triggerGameOver()
        }
    }

    private fun updateWalls(dt: Float) {
        val moveAmplitude = screenW * 0.11f

        for (wall in walls) {
            if (wall.isBroken) continue

            if (wall.type == WallType.MOVING) {
                wall.movePhase += dt * 2.4f
                val offset = (sin(wall.movePhase) * 0.5f + 0.5f) * moveAmplitude
                wall.x = if (wall.side == -1) {
                    wall.baseX + offset
                } else {
                    wall.baseX - offset
                }
            }

            if (wall.type == WallType.CRUMBLE && wall.crumbleTimer >= 0f) {
                wall.crumbleTimer += dt
                if (wall.crumbleTimer >= 0.5f) {
                    wall.isBroken = true
                    if (player.attachedWall == wall) {
                        player.attachedWall = null
                        player.attachedSide = 0
                        player.airJumpsLeft = 1
                    }
                    spawnBurstParticles(
                        x = wall.x + wall.width * 0.5f,
                        y = wall.y + wall.height * 0.5f,
                        count = 20,
                        color = wallCrumbleColor
                    )
                    soundManager.playCrack()
                    triggerHaptic(25, 150)
                }
            }
        }
    }

    private fun checkWallCollisions() {
        val half = player.size * 0.5f
        val pLeft = player.x - half
        val pRight = player.x + half
        val pTop = player.y - half
        val pBottom = player.y + half

        for (wall in walls) {
            if (wall.isBroken) continue

            val wLeft = wall.x
            val wRight = wall.x + wall.width
            val wTop = wall.y
            val wBottom = wall.y + wall.height

            if (pRight >= wLeft && pLeft <= wRight && pBottom >= wTop && pTop <= wBottom) {
                if (wall.type == WallType.SPIKE) {
                    triggerGameOver()
                    return
                }

                if (wall.side == -1 && player.vx <= 0f) {
                    attachPlayerToWall(wall)
                    return
                } else if (wall.side == 1 && player.vx >= 0f) {
                    attachPlayerToWall(wall)
                    return
                }
            }
        }
    }

    private fun attachPlayerToWall(wall: WallSegment) {
        player.attachedWall = wall
        player.attachedSide = wall.side
        player.lastWallSide = wall.side
        player.vx = 0f
        player.airJumpsLeft = 1
        player.isFlipping = false
        player.rotation = 0f
        player.angularVelocity = 0f

        player.scaleX = 0.74f
        player.scaleY = 1.28f

        player.x = if (wall.side == -1) {
            wall.x + wall.width + player.size * 0.5f
        } else {
            wall.x - player.size * 0.5f
        }

        if (wall.type == WallType.CRUMBLE && wall.crumbleTimer < 0f) {
            wall.crumbleTimer = 0f
        }

        if (wall.type == WallType.SPRING) {
            performPlayerJump()
        } else {
            triggerHaptic(12, 70)
        }
    }

    private fun triggerGameOver() {
        if (gameState == GameState.GAME_OVER) return
        gameState = GameState.GAME_OVER
        gameOverTimestampMs = System.currentTimeMillis()

        prefs.edit().putInt("high_score", highScore).apply()

        spawnBurstParticles(player.x, player.y, 35, wallSpikeColor)
        soundManager.playGameOver()
        triggerHaptic(80, 255)
        triggerScreenShake(0.28f, 18f)
    }

    private fun generateWallsUpTo(targetY: Float) {
        val wallThickness = screenW * 0.085f
        val corridorMargin = screenW * 0.08f
        val leftWallX = corridorMargin
        val rightWallX = screenW - corridorMargin - wallThickness

        val difficulty = (score / 60f).coerceIn(0f, 1f)

        while (nextWallGenY > targetY) {
            val generateLeft = lastLeftWallTop >= lastRightWallTop
            val side = if (generateLeft) -1 else 1
            val currentTop = if (generateLeft) lastLeftWallTop else lastRightWallTop

            val minGap = screenH * 0.14f
            val maxGap = screenH * (0.24f + difficulty * 0.10f)
            val gap = Random.nextFloat() * (maxGap - minGap) + minGap

            val minLen = screenH * (0.26f - difficulty * 0.08f)
            val maxLen = screenH * 0.44f
            val length = Random.nextFloat() * (maxLen - minLen) + minLen

            val wallBottomY = currentTop - gap
            val wallTopY = wallBottomY - length

            val wallType = pickWallType(difficulty)
            val baseX = if (side == -1) leftWallX else rightWallX

            walls.add(
                WallSegment(
                    x = baseX,
                    y = wallTopY,
                    width = wallThickness,
                    height = length,
                    side = side,
                    type = wallType,
                    baseX = baseX,
                    movePhase = Random.nextFloat() * PI.toFloat() * 2f
                )
            )

            if (wallType == WallType.SPIKE) {
                val oppSide = -side
                val oppBaseX = if (oppSide == -1) leftWallX else rightWallX
                val safeTop = wallTopY - screenH * 0.05f
                val safeLen = length + screenH * 0.10f
                walls.add(
                    WallSegment(
                        x = oppBaseX,
                        y = safeTop,
                        width = wallThickness,
                        height = safeLen,
                        side = oppSide,
                        type = WallType.NORMAL,
                        baseX = oppBaseX
                    )
                )
                if (oppSide == -1) lastLeftWallTop = safeTop else lastRightWallTop = safeTop
            }

            if (generateLeft) {
                lastLeftWallTop = wallTopY
            } else {
                lastRightWallTop = wallTopY
            }
            nextWallGenY = min(lastLeftWallTop, lastRightWallTop)
        }
    }

    private fun pickWallType(difficulty: Float): WallType {
        if (score < 4) return WallType.NORMAL
        val roll = Random.nextFloat()
        return when {
            roll < 0.16f + difficulty * 0.12f -> WallType.SPIKE
            roll < 0.28f + difficulty * 0.14f -> WallType.CRUMBLE
            roll < 0.38f + difficulty * 0.12f -> WallType.MOVING
            roll < 0.48f -> WallType.SPRING
            else -> WallType.NORMAL
        }
    }

    private fun spawnBurstParticles(x: Float, y: Float, count: Int, color: Int) {
        for (i in 0 until count) {
            val angle = Random.nextFloat() * PI.toFloat() * 2f
            val speed = Random.nextFloat() * 340f + 90f
            particles.add(
                Particle(
                    x = x,
                    y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    size = Random.nextFloat() * 9f + 5f,
                    alpha = 1f,
                    life = 0f,
                    maxLife = Random.nextFloat() * 0.35f + 0.25f,
                    color = color
                )
            )
        }
    }

    private fun updateParticles(dt: Float) {
        val iterator = particles.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            p.life += dt
            if (p.life >= p.maxLife) {
                iterator.remove()
            } else {
                p.x += p.vx * dt
                p.y += p.vy * dt
                p.vy += 450f * dt
                p.alpha = 1f - (p.life / p.maxLife)
            }
        }
    }

    private fun triggerScreenShake(duration: Float, magnitude: Float) {
        screenShakeTime = duration
        screenShakeMagnitude = magnitude
    }

    private fun render() {
        val canvas = holder.lockCanvas() ?: return
        try {
            canvas.save()

            canvas.drawRect(0f, 0f, screenW, screenH, bgPaint)
            drawBackgroundGrid(canvas)

            if (gameState == GameState.PLAYING || gameState == GameState.PAUSED) {
                canvas.drawText(
                    score.toString(),
                    screenW * 0.5f,
                    screenH * 0.46f,
                    scoreBgTextPaint
                )
            }

            var shakeX = 0f
            var shakeY = 0f
            if (screenShakeTime > 0f) {
                shakeX = (Random.nextFloat() - 0.5f) * 2f * screenShakeMagnitude
                shakeY = (Random.nextFloat() - 0.5f) * 2f * screenShakeMagnitude
            }
            canvas.translate(shakeX, -cameraY + shakeY)

            drawWalls(canvas)
            drawParticles(canvas)

            if (gameState != GameState.GAME_OVER) {
                drawPlayer(canvas)
            }

            canvas.restore()

            drawHudAndOverlays(canvas)

        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    private fun drawBackgroundGrid(canvas: Canvas) {
        val step = screenW / 6f
        val offsetY = (-cameraY * 0.35f) % step
        var y = offsetY - step
        while (y < screenH + step) {
            canvas.drawLine(0f, y, screenW, y, gridPaint)
            y += step
        }
        var x = step
        while (x < screenW) {
            canvas.drawLine(x, 0f, x, screenH, gridPaint)
            x += step
        }
    }

    private fun drawWalls(canvas: Canvas) {
        val cornerRadius = 10f * density
        val rect = RectF()

        for (wall in walls) {
            if (wall.isBroken) continue

            var crumbleShake = 0f
            if (wall.type == WallType.CRUMBLE && wall.crumbleTimer >= 0f) {
                crumbleShake = (Random.nextFloat() - 0.5f) * 10f
            }

            rect.set(
                wall.x + crumbleShake,
                wall.y,
                wall.x + wall.width + crumbleShake,
                wall.y + wall.height
            )

            wallPaint.color = when (wall.type) {
                WallType.NORMAL -> wallNormalColor
                WallType.SPIKE -> Color.parseColor("#2C1618")
                WallType.SPRING -> wallSpringColor
                WallType.CRUMBLE -> wallCrumbleColor
                WallType.MOVING -> wallMovingColor
            }

            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, wallPaint)

            if (wall.type == WallType.SPIKE) {
                val spikeSize = wall.width * 0.52f
                val step = spikeSize * 1.45f
                var sy = wall.y + step * 0.6f
                val path = Path()

                while (sy < wall.y + wall.height - step * 0.6f) {
                    path.reset()
                    if (wall.side == -1) {
                        val baseX = wall.x + wall.width - 2f
                        path.moveTo(baseX, sy - spikeSize * 0.5f)
                        path.lineTo(baseX + spikeSize, sy)
                        path.lineTo(baseX, sy + spikeSize * 0.5f)
                    } else {
                        val baseX = wall.x + 2f
                        path.moveTo(baseX, sy - spikeSize * 0.5f)
                        path.lineTo(baseX - spikeSize, sy)
                        path.lineTo(baseX, sy + spikeSize * 0.5f)
                    }
                    path.close()
                    canvas.drawPath(path, spikePaint)
                    sy += step
                }
            }
        }
    }

    private fun drawParticles(canvas: Canvas) {
        for (p in particles) {
            particlePaint.color = p.color
            particlePaint.alpha = (p.alpha * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(p.x, p.y, p.size * p.alpha, particlePaint)
        }
    }

    private fun drawPlayer(canvas: Canvas) {
        canvas.save()
        canvas.translate(player.x, player.y)
        canvas.rotate(player.rotation)
        canvas.scale(player.scaleX, player.scaleY)

        val half = player.size * 0.5f
        val bodyRect = RectF(-half, -half, half, half)
        val radius = player.size * 0.24f

        playerPaint.color = accentColor
        canvas.drawRoundRect(bodyRect, radius, radius, playerPaint)

        if (player.attachedWall == null && player.airJumpsLeft > 0) {
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 2.5f * density
            }
            canvas.drawRoundRect(bodyRect, radius, radius, ringPaint)
        }

        val eyeOffsetX = player.size * 0.18f
        val eyeOffsetY = -player.size * 0.06f
        val eyeRadius = player.size * 0.14f
        val pupilRadius = eyeRadius * 0.52f

        val lookShiftX = player.eyeLookX * (eyeRadius * 0.35f)
        val lookShiftY = player.eyeLookY * (eyeRadius * 0.35f)

        canvas.drawCircle(-eyeOffsetX, eyeOffsetY, eyeRadius, eyeWhitePaint)
        canvas.drawCircle(-eyeOffsetX + lookShiftX, eyeOffsetY + lookShiftY, pupilRadius, eyePupilPaint)

        canvas.drawCircle(eyeOffsetX, eyeOffsetY, eyeRadius, eyeWhitePaint)
        canvas.drawCircle(eyeOffsetX + lookShiftX, eyeOffsetY + lookShiftY, pupilRadius, eyePupilPaint)

        canvas.restore()
    }

    private fun drawHudAndOverlays(canvas: Canvas) {
        val cardRadius = 24f * density

        drawStylusStatusBadge(canvas)

        when (gameState) {
            GameState.MENU -> {
                val cardW = screenW * 0.86f
                val cardH = 260f * density
                val left = (screenW - cardW) * 0.5f
                val top = screenH * 0.24f
                actionCardRect.set(left, top, left + cardW, top + cardH)

                canvas.drawRoundRect(actionCardRect, cardRadius, cardRadius, cardPaint)
                canvas.drawRoundRect(actionCardRect, cardRadius, cardRadius, cardBorderPaint)

                titleTextPaint.textSize = 32f * density
                canvas.drawText("S-WALL KICKERS", screenW * 0.5f, top + 58f * density, titleTextPaint)

                bodyTextPaint.color = accentColor
                bodyTextPaint.textSize = 18f * density
                canvas.drawText("РЕКОРД: $highScore", screenW * 0.5f, top + 96f * density, bodyTextPaint)

                bodyTextPaint.color = Color.parseColor("#EBEBF5")
                bodyTextPaint.textSize = 15f * density
                canvas.drawText(
                    "Поднесите S Pen к экрану и нажмите",
                    screenW * 0.5f,
                    top + 146f * density,
                    bodyTextPaint
                )
                canvas.drawText(
                    "кнопку стилуса для старта и прыжка",
                    screenW * 0.5f,
                    top + 170f * density,
                    bodyTextPaint
                )

                val btnRect = RectF(
                    left + 24f * density,
                    top + 194f * density,
                    left + cardW - 24f * density,
                    top + cardH - 20f * density
                )
                val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
                canvas.drawRoundRect(btnRect, 16f * density, 16f * density, btnPaint)

                val btnTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 16f * density
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                }
                canvas.drawText("НАЖАТЬ КНОПКУ S PEN", screenW * 0.5f, btnRect.centerY() + 6f * density, btnTextPaint)
            }

            GameState.PLAYING, GameState.PAUSED -> {
                canvas.drawRoundRect(pauseBtnRect, 16f * density, 16f * density, cardPaint)
                canvas.drawRoundRect(pauseBtnRect, 16f * density, 16f * density, cardBorderPaint)

                val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    strokeWidth = 3f * density
                    strokeCap = Paint.Cap.ROUND
                }
                val cx = pauseBtnRect.centerX()
                val cy = pauseBtnRect.centerY()
                if (gameState == GameState.PLAYING) {
                    canvas.drawLine(cx - 5f * density, cy - 8f * density, cx - 5f * density, cy + 8f * density, iconPaint)
                    canvas.drawLine(cx + 5f * density, cy - 8f * density, cx + 5f * density, cy + 8f * density, iconPaint)
                } else {
                    val playPath = Path().apply {
                        moveTo(cx - 5f * density, cy - 9f * density)
                        lineTo(cx + 8f * density, cy)
                        lineTo(cx - 5f * density, cy + 9f * density)
                        close()
                    }
                    iconPaint.style = Paint.Style.FILL
                    canvas.drawPath(playPath, iconPaint)
                }

                canvas.drawRoundRect(soundBtnRect, 16f * density, 16f * density, cardPaint)
                canvas.drawRoundRect(soundBtnRect, 16f * density, 16f * density, cardBorderPaint)
                val soundLabel = if (soundManager.isMuted) "OFF" else "SFX"
                val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (soundManager.isMuted) Color.GRAY else accentColor
                    textSize = 12f * density
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                }
                canvas.drawText(soundLabel, soundBtnRect.centerX(), soundBtnRect.centerY() + 4f * density, smallPaint)

                if (gameState == GameState.PAUSED) {
                    val cardW = screenW * 0.8f
                    val cardH = 160f * density
                    val left = (screenW - cardW) * 0.5f
                    val top = (screenH - cardH) * 0.5f
                    actionCardRect.set(left, top, left + cardW, top + cardH)

                    canvas.drawRoundRect(actionCardRect, cardRadius, cardRadius, cardPaint)
                    canvas.drawRoundRect(actionCardRect, cardRadius, cardRadius, cardBorderPaint)

                    titleTextPaint.textSize = 26f * density
                    canvas.drawText("ПАУЗА", screenW * 0.5f, top + 64f * density, titleTextPaint)

                    bodyTextPaint.textSize = 15f * density
                    canvas.drawText("Нажмите кнопку S Pen для продолжения", screenW * 0.5f, top + 108f * density, bodyTextPaint)
                }
            }

            GameState.GAME_OVER -> {
                val cardW = screenW * 0.86f
                val cardH = 270f * density
                val left = (screenW - cardW) * 0.5f
                val top = (screenH - cardH) * 0.5f
                actionCardRect.set(left, top, left + cardW, top + cardH)

                canvas.drawRoundRect(actionCardRect, cardRadius, cardRadius, cardPaint)
                canvas.drawRoundRect(actionCardRect, cardRadius, cardRadius, cardBorderPaint)

                titleTextPaint.textSize = 30f * density
                canvas.drawText("ИГРА ОКОНЧЕНА", screenW * 0.5f, top + 56f * density, titleTextPaint)

                val bigScorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    textSize = 48f * density
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                }
                canvas.drawText("$score", screenW * 0.5f, top + 118f * density, bigScorePaint)

                bodyTextPaint.color = Color.parseColor("#AEAEB2")
                bodyTextPaint.textSize = 16f * density
                canvas.drawText("ЛУЧШИЙ РЕКОРД: $highScore", screenW * 0.5f, top + 154f * density, bodyTextPaint)

                val canRestart = System.currentTimeMillis() - gameOverTimestampMs >= 500L
                val btnRect = RectF(
                    left + 24f * density,
                    top + 184f * density,
                    left + cardW - 24f * density,
                    top + cardH - 22f * density
                )
                val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (canRestart) accentColor else Color.parseColor("#3A3A3C")
                }
                canvas.drawRoundRect(btnRect, 18f * density, 18f * density, btnPaint)

                val btnTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (canRestart) Color.BLACK else Color.GRAY
                    textSize = 16f * density
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                }
                canvas.drawText(
                    if (canRestart) "РЕСТАРТ (КНОПКА S PEN)" else "ПОДОЖДИТЕ...",
                    screenW * 0.5f,
                    btnRect.centerY() + 6f * density,
                    btnTextPaint
                )
            }
        }
    }

    private fun drawStylusStatusBadge(canvas: Canvas) {
        val badgeW = screenW * 0.72f
        val badgeH = 34f * density
        val left = (screenW - badgeW) * 0.5f
        val top = 48f * density
        val rect = RectF(left, top, left + badgeW, top + badgeH)

        if (gameState == GameState.PLAYING && !isStylusHovering) return

        canvas.drawRoundRect(rect, 17f * density, 17f * density, cardPaint)
        canvas.drawRoundRect(rect, 17f * density, 17f * density, cardBorderPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isStylusHovering) Color.parseColor("#32D74B") else Color.parseColor("#FF9F0A")
        }
        canvas.drawCircle(left + 18f * density, rect.centerY(), 5f * density, dotPaint)

        val statusText = if (isStylusHovering) {
            "S Pen активен — жмите кнопку"
        } else {
            "Стилус готов — поднесите к экрану"
        }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12.5f * density
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        canvas.drawText(statusText, left + 30f * density, rect.centerY() + 4.5f * density, textPaint)
    }
}
