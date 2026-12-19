package com.coloros16.liquidglass.hook
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import java.lang.ref.WeakReference

/** Reversible production attachment, also exercised directly by the Android rendering probe. */
internal class KeyguardGlassAttachment(view:View,val role:Int,native:RenderEffect?=null,
    private val change:((()->Unit)->Unit)={it()},
    private val setEffect:(View,RenderEffect?)->Unit={v,e->v.setRenderEffect(e)},
    private val outerGlyph:Boolean=false) {
    private val view=WeakReference(view)
    var originalEffect=native
    var originalBackground:Drawable?=view.background
    val imageSlot=role==KeyguardGlassPolicy.SHORTCUT && view is ImageView &&
        runCatching { view.resources.getResourceEntryName(view.id)=="affordance_background_circle" }.getOrDefault(false)
    var originalImage:Drawable?=(view as? ImageView)?.drawable
    val background=if(role==KeyguardGlassPolicy.TEXT)null else KeyguardGlassMaterial.Background(role==KeyguardGlassPolicy.SHORTCUT)
    private val material by lazy { background?.material ?: KeyguardGlassMaterial(true) }
    var applied=false;private set
    fun compose(native:RenderEffect?):RenderEffect? {
        if(role==KeyguardGlassPolicy.CARD)return null
        if(role!=KeyguardGlassPolicy.TEXT)return native
        if(!outerGlyph && KeyguardGlyphDraw.owns(view.get()))return null
        return material.effect
    }
    fun apply(image:Bitmap,matrix:FloatArray,screenW:Int,screenH:Int,strength:Float,corner:Float,zoom:Float=1f) {
        val v=view.get() ?: return
        material.update(image,matrix,v.width.toFloat(),v.height.toFloat(),screenW,screenH,strength,corner,zoom)
        background?.radius=corner
        applied=true
        try {
            change { if(role==KeyguardGlassPolicy.TEXT) {
                    val effect=material.effect
                    if(!outerGlyph && effect!=null && KeyguardGlyphDraw.bind(v,effect))setEffect(v,null)
                    else setEffect(v,compose(originalEffect))
                }
                else if(role==KeyguardGlassPolicy.CARD) {
                    if(originalEffect!=null)setEffect(v,null)
                    if(v.background!==background)v.background=background
                }
                else if(role==KeyguardGlassPolicy.SHORTCUT && KeyguardLayeredShortcut.host(v)) {
                    if(!KeyguardLayeredShortcut.supported(v)) {
                        KeyguardLayeredShortcut.unbind(v)
                        return@change
                    }
                    val circle=checkNotNull(background)
                    val transform=Matrix();val coords=FloatArray(9)
                    val weakButton=WeakReference(v as ImageView)
                    check(KeyguardLayeredShortcut.bind(v as ImageView,circle) { bounds ->
                        val button=weakButton.get() ?: return@bind
                        transform.reset();button.transformMatrixToGlobal(transform)
                        transform.preTranslate(button.paddingLeft.toFloat(),button.paddingTop.toFloat())
                        transform.preConcat(button.imageMatrix)
                        transform.preTranslate(bounds.left.toFloat(),bounds.top.toFloat())
                        transform.getValues(coords)
                        circle.radius=minOf(bounds.width(),bounds.height())*.5f
                        material.update(image,coords,bounds.width().toFloat(),bounds.height().toFloat(),screenW,screenH,
                            strength,minOf(bounds.width(),bounds.height())*.5f,zoom)
                    }) { "Native shortcut layer hook unavailable" }
                } else if(imageSlot)(v as ImageView).setImageDrawable(background) else v.background=background }
        } catch(error:Throwable) {
            // A vendor setter can throw after applying its value. Undo our partial assignment.
            try { restore() } catch(_:Throwable) { }
            throw error
        }
    }
    fun restore() {
        if(!applied)return
        val v=view.get() ?: return
        try {
            change { if(role==KeyguardGlassPolicy.TEXT)setEffect(v,originalEffect)
                else if(role==KeyguardGlassPolicy.CARD) {
                    if(v.background===background)v.background=originalBackground
                    if(originalEffect!=null)setEffect(v,originalEffect)
                }
                else if(imageSlot) { if((v as ImageView).drawable===background)v.setImageDrawable(originalImage) }
                else if(v.background===background)v.background=originalBackground }
        } finally {
            KeyguardGlyphDraw.unbind(v);KeyguardLayeredShortcut.unbind(v)
            applied=false;material.clearImage()
        }
    }
}
