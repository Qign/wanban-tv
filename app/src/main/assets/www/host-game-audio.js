(function(){
  if(window.__wanbanSetGameSound)return;
  var enabled=__ENABLED__, wanted=new WeakMap(), gates=new Map();
  var proto=window.HTMLMediaElement&&HTMLMediaElement.prototype;
  var mute=proto&&Object.getOwnPropertyDescriptor(proto,'muted');
  function applyMedia(el){if(!mute)return;if(!wanted.has(el))wanted.set(el,mute.get.call(el));mute.set.call(el,!enabled||wanted.get(el));}
  if(mute&&mute.configurable)Object.defineProperty(proto,'muted',{
    configurable:true,get:mute.get,set:function(v){wanted.set(this,!!v);mute.set.call(this,!enabled||!!v);}
  });
  if(window.AudioNode){
    var connect=AudioNode.prototype.connect;
    AudioNode.prototype.connect=function(target){
      var args=Array.prototype.slice.call(arguments),ctx=this.context;
      if(ctx&&target===ctx.destination){
        var gate=gates.get(ctx);
        if(!gate){gate=ctx.createGain();gate.gain.value=enabled?1:0;connect.call(gate,ctx.destination);gates.set(ctx,gate);}
        args[0]=gate;
      }
      return connect.apply(this,args);
    };
    var disconnect=AudioNode.prototype.disconnect;
    AudioNode.prototype.disconnect=function(target){
      var args=Array.prototype.slice.call(arguments),gate=gates.get(this.context);
      if(gate&&target===this.context.destination)args[0]=gate;
      return disconnect.apply(this,args);
    };
  }
  function refresh(){document.querySelectorAll('audio,video').forEach(applyMedia);}
  window.__wanbanSetGameSound=function(on){
    enabled=!!on;refresh();gates.forEach(function(gate,ctx){gate.gain.setValueAtTime(enabled?1:0,ctx.currentTime);});
    if(window.__setSoundEnabled)window.__setSoundEnabled(enabled);
    window.dispatchEvent(new CustomEvent('wanban-sound',{detail:{enabled:enabled}}));
  };
  document.addEventListener('play',function(e){if(e.target instanceof HTMLMediaElement)applyMedia(e.target);},true);
  new MutationObserver(refresh).observe(document,{childList:true,subtree:true});
  refresh();
})();
