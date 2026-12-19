/* DreamGlass contributors, 2026-10-30. GPL-3.0. COS17 shortcut composition. */
package com.coloros16.liquidglass.hook
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.os.SystemClock
import com.coloros16.liquidglass.engine.KeyguardShortcutMotion
import android.widget.ImageView
import com.coloros16.liquidglass.diagnostics.RuntimeDiagnostics
import java.lang.ref.WeakReference
import java.util.WeakHashMap

import io.github.libxposed.api.XposedInterface

// 保留系统按钮及其事件链，静止时替换圆底与图标的绘制。
internal object KeyguardLayeredShortcut {
    private val owners=WeakHashMap<View,Composite>()
    private const val NATIVE="com.oplus.keyguard.ui.base.widget.OplusLaunchableImageView"
    private const val SYSTEM="com.oplus.systemui.keyguard.view.OplusLaunchableImageView"
    private fun nativeType(v:View):Class<*>? {
        var type:Class<*>?=v.javaClass
        while(type!=null) { if(type.name==NATIVE || type.name==SYSTEM)return type;type=type.superclass };return null
    }
    fun host(v:View)=v is ImageView && nativeType(v)!=null
    fun supported(v:View)=host(v) && v is ImageView &&
        (v.drawable as? LayerDrawable)?.numberOfLayers?.let { it==3 }==true
    private var api:XposedInterface?=null
    private val routes=WeakHashMap<Class<*>,Boolean>()
    fun install(value:XposedInterface) { api=value }

    private fun route(type:Class<*>):Boolean {
        routes[type]?.let { return it }
        val module=api ?: return false
        val ready=runCatching {
            val draw=type.getDeclaredMethod("onDraw",Canvas::class.java)
            module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val owner=chain.thisObject as? ImageView
                val canvas=chain.getArg(0) as? Canvas
                val composite=if(owner!=null && android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) owners[owner] else null
                if(canvas!=null && composite?.compose(canvas)==true) null else chain.proceed()
            }
            true
        }.getOrElse {
            RuntimeDiagnostics.mark("keyguard_shortcut_error","按钮保留原绘制 ${it.javaClass.simpleName}")
            false
        }
        routes[type]=ready
        return ready
    }

    fun bind(view:ImageView,replacement:Drawable,prepare:(Rect)->Unit):Boolean {
        if(!supported(view) || !route(nativeType(view) ?: return false))return false
        return bindLayers(view,replacement,prepare)
    }
    // 独立预览图层与原生按钮共用合成方法。
    internal fun bindLayers(view:ImageView,replacement:Drawable,prepare:(Rect)->Unit):Boolean {
        if((view.drawable as? LayerDrawable)?.numberOfLayers?.let { it==3 }!=true)return false
        val old=owners[view]
        if(old!=null && old.material===replacement) {
            old.prepare=prepare;old.setBounds(0,0,view.width,view.height);view.invalidate();return true
        }
        unbind(view)
        val composite=Composite(view,replacement,prepare)
        composite.setBounds(0,0,view.width,view.height);owners[view]=composite
        if(host(view))view.invalidate() else view.overlay.add(composite)
        RuntimeDiagnostics.mark("keyguard_shortcut_layers","按钮合成层已绑定：GPU 玻璃背景与原生图标")
        return true
    }
    fun unbind(view:View) { owners.remove(view)?.let { if(host(view))view.invalidate() else view.overlay.remove(it) } }

    fun updateState(view:View) { owners[view]?.syncState(view) }

    // 宿主自行维护触摸及激活状态，合成层只读取它们。
    private class Composite(view:ImageView,val material:Drawable,var prepare:(Rect)->Unit):Drawable() {
        val owner=WeakReference(view)
        var drawAlpha=255
        private val glow=Paint(Paint.ANTI_ALIAS_FLAG)
        private var down=false
        private var lit=false
        private var pressStart=0L
        private var pressFrom=0f
        private fun pressure(now:Long)=KeyguardShortcutMotion.pressure(pressFrom,down,now-pressStart)
        fun syncState(view:View) {
            val pressed=view.isEnabled && view.isPressed
            val active=view.isActivated || view.isSelected
            if(pressed==down && active==lit)return
            if(pressed!=down) {
                val now=SystemClock.uptimeMillis()
                pressFrom=pressure(now)
                pressStart=now
                down=pressed
            }
            lit=active
            view.invalidate()
        }
        val imageScale=runCatching { (nativeType(view) ?: view.javaClass).getMethod("getImageScale") }.getOrNull()
        val circleRadius=runCatching { (nativeType(view) ?: view.javaClass).getMethod("getCircleRadius") }.getOrNull()
        private val scaleField=runCatching { nativeType(view)?.getDeclaredField("mImageScale")?.apply { isAccessible=true } }.getOrNull()
        private val type=nativeType(view)
        // 根据启动动画参数类型识别插件保存的状态。
        private val launchState=runCatching {
            val cls=type ?: return@runCatching null
            val field=cls.declaredFields.firstOrNull { it.name=="state" } ?: run {
                val setter=cls.declaredMethods.single { it.name=="setAnimationState" && it.parameterCount==1 }
                cls.declaredFields.single { it.type==setter.parameterTypes[0] }
            }
            field.apply { isAccessible=true }
        }.getOrNull()
        private val finishing=runCatching { nativeType(view)?.getDeclaredField("mFinishing")?.apply { isAccessible=true } }.getOrNull()
        private val reset=runCatching { nativeType(view)?.getDeclaredField("mResetCircle")?.apply { isAccessible=true } }.getOrNull()
        override fun draw(canvas:Canvas) { compose(canvas) }
        fun compose(canvas:Canvas):Boolean {
            val view=owner.get() ?: return false
            if(!canvas.isHardwareAccelerated || !view.isShown || drawAlpha==0)return false
            val scale=runCatching { (imageScale?.invoke(view) as? Number)?.toFloat() ?: scaleField?.getFloat(view) ?: 1f }.getOrDefault(0f)
            val radius=runCatching { (circleRadius?.invoke(view) as? Number)?.toFloat() ?: 0f }.getOrDefault(1f)
            if(!KeyguardShortcutMotion.canCompose(scale,radius,view.width,view.height) || radius>0f)return false
            if(type!=null && launchState==null)return false
            if(runCatching { launchState?.get(view)!=null || finishing?.getBoolean(view)==true ||
                    reset?.getBoolean(view)==true }.getOrDefault(true))return false
            syncState(view)
            val native=view.drawable as? LayerDrawable ?: return false
            if(native.numberOfLayers!=3)return false
            // 插件把完整内容区居中放在图标的固有尺寸内。
            if(type?.name==NATIVE) {
                val width=view.width-view.paddingLeft-view.paddingRight
                val height=view.height-view.paddingTop-view.paddingBottom
                if(width<=0 || height<=0 || native.intrinsicWidth<=0 || native.intrinsicHeight<=0)return false
                val left=(native.intrinsicWidth-width)/2
                val top=(native.intrinsicHeight-height)/2
                native.setBounds(left,top,left+width,top+height)
            }
            val rect=native.getDrawable(0).bounds
            if(rect.isEmpty || view.imageAlpha==0 || native.getDrawable(2).bounds.isEmpty)return false
            val outer=canvas.save()
            try {
                canvas.translate(view.paddingLeft.toFloat(),view.paddingTop.toFloat());canvas.concat(view.imageMatrix)
                val now=SystemClock.uptimeMillis()
                val amount=pressure(now)
                if(now-pressStart < (if(down) KeyguardShortcutMotion.PRESS_MS else KeyguardShortcutMotion.RELEASE_MS))view.postInvalidateOnAnimation()
                val cx=rect.exactCenterX()
                val cy=rect.exactCenterY()
                val r=minOf(rect.width(),rect.height())*.5f
                val pressScale=if(view.background==null)1f-.035f*amount else 1f
                canvas.scale(pressScale,pressScale,cx,cy)
                prepare(rect)
                val alpha=view.imageAlpha*drawAlpha/255
                val save=if(alpha<255)canvas.saveLayerAlpha(rect.left.toFloat(),rect.top.toFloat(),rect.right.toFloat(),rect.bottom.toFloat(),alpha) else canvas.save()
                try {
                    canvas.translate(rect.left.toFloat(),rect.top.toFloat())
                    material.setBounds(0,0,rect.width(),rect.height());material.draw(canvas)
                } finally { canvas.restoreToCount(save) }
                ShortcutSurface.draw(canvas,glow,cx,cy,r,lit,amount,alpha,glass=true)
                native.getDrawable(2).draw(canvas)
                RuntimeDiagnostics.mark("keyguard_shortcut_draw","按钮玻璃背景与原生图标已实际合成绘制")
                return true
            } catch(error:Throwable) {
                RuntimeDiagnostics.mark("keyguard_shortcut_error","${error.javaClass.simpleName}: ${error.message}")
                return false
            } finally { canvas.restoreToCount(outer) }
        }
        override fun setAlpha(alpha:Int) { drawAlpha=alpha;invalidateSelf() }
        override fun setColorFilter(filter:ColorFilter?) {}
        @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
}
