package app.streamforge.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

private const val vertex = """
attribute vec4 aPos;
varying vec2 uv;
void main(){gl_Position=aPos;uv=aPos.xy*0.5+0.5;}
"""

private const val composite = """
precision highp float;
varying vec2 uv;
uniform sampler2D sourceFrame;
uniform sampler2D matte;
uniform sampler2D wallpaper;
uniform vec2 fitScale;
uniform vec2 cropScale;
uniform vec4 fx;
uniform vec4 key;
uniform float person;
void main(){
  vec2 p=uv-0.5;
  vec2 cover=p*cropScale+0.5;
  vec2 q=p*fitScale+0.5;
  if(fx.y==1.0) q.x+=0.021*sin(floor(q.y*18.)*81.+floor(fx.x*14.));
  if(fx.y==2.0) q=(q-0.5)*0.95+0.5+0.017*vec2(sin(fx.x*37.),cos(fx.x*49.));
  vec3 src=texture2D(sourceFrame,q).rgb;
  if(fx.y==3.0){
    src.r=texture2D(sourceFrame,q+vec2(.008,0.)).r;
    src.b=texture2D(sourceFrame,q-vec2(.008,0.)).b;
  }
  float inside=step(0.,q.x)*step(q.x,1.)*step(0.,q.y)*step(q.y,1.);
  float a=1.;
  float d=1.;
  if(key.x==1.) d=.43-length(p);
  if(key.x==2.) d=.38-max(abs(p.x),abs(p.y));
  if(key.x==3.) d=p.x;
  if(key.x==4.) d=.22-abs(p.y);
  if(key.x==5.){
    float chroma=src.g-max(src.r,src.b);
    d=.15-chroma;
    src.g=min(src.g,max(src.r,src.b)+.035);
  }
  if(key.x>0.)a=smoothstep(-key.y,key.y,d);
  if(person>0.5) a*=smoothstep(.25,.75,texture2D(matte,vec2(q.x,1.-q.y)).r);
  if(key.z>0.) a=1.-a;
  vec3 bg=vec3(0.);
  if(fx.z==1.) bg=vec3(1.);
  if(fx.z==2.){
    for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++){
       bg+=texture2D(sourceFrame,cover+.016*vec2(float(i),float(j))).rgb*.04;
    }
  }
  if(fx.z==3.) bg=texture2D(wallpaper,vec2(uv.x,1.-uv.y)).rgb;
  vec3 rgb=mix(bg,src,inside*a);
  if(fx.w>0.) rgb=mix(rgb,vec3(1.),fx.w);
  gl_FragColor=vec4(rgb,1.);
}
"""

@OptIn(UnstableApi::class)
private fun program(source:String) = GlProgram(vertex,source).apply {
    setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(),4)
}

@OptIn(UnstableApi::class)
private class PortraitMatte {
    private val model=Segmentation.getClient(SelfieSegmenterOptions.Builder()
        .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).build())
    private val n=256
    private val image=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888)
    private val pixels=ByteBuffer.allocateDirect(n*n*4).order(ByteOrder.nativeOrder())
    private val mask=IntArray(n*n)
    private val sample=GlUtil.createTexture(n,n,false)
    private val fbo=GlUtil.createFboForTexture(sample)
    val texture=GlUtil.createTexture(n,n,false)
    private val copy=program("""precision mediump float; varying vec2 uv; uniform sampler2D src;
        void main(){gl_FragColor=texture2D(src,vec2(uv.x,1.-uv.y));}""")
    fun update(input:Int,w:Int,h:Int) {
        val previous=IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING,previous,0)
        try {
            GlUtil.focusFramebufferUsingCurrentContext(fbo,n,n)
            copy.use()
            copy.setSamplerTexIdUniform("src",input,0)
            copy.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
            pixels.clear()
            GLES20.glReadPixels(0,0,n,n,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,pixels)
            pixels.rewind()
            image.copyPixelsFromBuffer(pixels)
            val result=Tasks.await(model.process(InputImage.fromBitmap(image,0)),5,TimeUnit.SECONDS)
            val buffer=result.buffer
            buffer.rewind()
            for(i in mask.indices) {
                val v=(buffer.float*255).toInt().coerceIn(0,255)
                mask[i]=android.graphics.Color.rgb(v,v,v)
            }
            image.setPixels(mask,0,n,0,0,n,n)
            GlUtil.setTexture(texture,image)
        } finally { GlUtil.focusFramebufferUsingCurrentContext(previous[0],w,h) }
    }
    fun close() {
        model.close()
        copy.delete()
        image.recycle()
        GlUtil.deleteFbo(fbo)
        GlUtil.deleteTexture(texture)
        GlUtil.deleteTexture(sample)
    }
}

@OptIn(UnstableApi::class)
internal class EditorCompositor(private val clip: EditClip, private val options:EditOptions,
    private val w:Int, private val h:Int, private val offset:Long):GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        object : BaseGlShaderProgram(useHdr,1) {
            private val shader=program(composite)
            private val style=clip.style
            private val person=if(style.cutout) PortraitMatte() else null
            private val wallpaper=if(options.background=="Image" && options.backgroundUri.isNotBlank())
                GlUtil.createTexture(loadEditImage(context,Uri.parse(options.backgroundUri),maxOf(w,h))) else 0
            override fun configure(inputWidth:Int,inputHeight:Int):Size {
                val r=(w.toFloat()/h)/(inputWidth.toFloat()/inputHeight)
                val fit=floatArrayOf(maxOf(1f,r),maxOf(1f,1f/r))
                val crop=floatArrayOf(minOf(1f,r),minOf(1f,1f/r))
                shader.setFloatsUniform("fitScale",if (clip.fill) crop else fit)
                shader.setFloatsUniform("cropScale",crop)
                return Size(w,h)
            }
            override fun drawFrame(inputTexId:Int,presentationTimeUs:Long) {
                try {
                    val t=(presentationTimeUs/1000-offset).coerceIn(0L,clip.length)
                    person?.update(inputTexId,w,h)
                    shader.use()
                    shader.setSamplerTexIdUniform("sourceFrame",inputTexId,0)
                    shader.setSamplerTexIdUniform("matte",person?.texture ?: inputTexId,1)
                    shader.setSamplerTexIdUniform("wallpaper",if(wallpaper!=0) wallpaper else inputTexId,2)
                    shader.setFloatUniform("person",if(person!=null) 1f else 0f)
                    val flash=if(style.transition=="Flash") (1f-(clip.length-t)/260f).coerceIn(0f,1f) else 0f
                    shader.setFloatsUniform("fx",floatArrayOf(t/1000f,
                        listOf("None","Glitch","Shake","RGB split").indexOf(style.effect).toFloat(),
                        listOf("Black","White","Blur","Image").indexOf(options.background).toFloat(),flash))
                    shader.setFloatsUniform("key",floatArrayOf(
                        listOf("None","Circle","Rectangle","Linear","Mirror","Green screen").indexOf(style.mask).toFloat(),
                        style.feather.coerceAtLeast(.001f), if(style.invert) 1f else 0f,0f))
                    shader.bindAttributesAndUniforms()
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
                } catch(e:Exception) { throw androidx.media3.common.VideoFrameProcessingException(e,presentationTimeUs) }
            }
            override fun release() {
                try {
                    person?.close()
                    if(wallpaper!=0) GlUtil.deleteTexture(wallpaper)
                    shader.delete()
                } finally { super.release() }
            }
        }
}
