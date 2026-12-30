package com.musefid.app

import android.content.Context
import android.view.View
import android.webkit.WebView
import java.io.File

/** Saat "Jaga akun hidup" nyala, halaman tetap dianggap terlihat walau tertutup layar lain. */
class LiveWebView(context: Context) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        val keep = File(context.filesDir, "keepalive").exists()
        super.onWindowVisibilityChanged(if (keep) View.VISIBLE else visibility)
    }

    companion object {
        // Cadangan kalau requestAnimationFrame tertahan di latar belakang
        const val KEEP_FRAMES = """(function(){
var raf=window.requestAnimationFrame.bind(window),caf=window.cancelAnimationFrame.bind(window),n=0,m=new Map();
window.requestAnimationFrame=function(cb){
  var id=++n,run=function(t){var j=m.get(id);if(!j)return;m.delete(id);caf(j[0]);clearTimeout(j[1]);cb(t)};
  m.set(id,[raf(run),setTimeout(function(){run(performance.now())},250)]);
  return id;
};
window.cancelAnimationFrame=function(id){var j=m.get(id);if(j){m.delete(id);caf(j[0]);clearTimeout(j[1])}};
})();
document.addEventListener('focusin',function(e){if(e.target.tagName==='TEXTAREA')e.target.setAttribute('enterkeyhint','enter')},true);
['keydown','keypress'].forEach(function(n){window.addEventListener(n,function(e){
  if(e.isTrusted&&e.key==='Enter'&&e.target.tagName==='TEXTAREA')e.stopImmediatePropagation();
},true)});"""
    }
}
