// The local page is the only document loaded by this host. It has no network permission.
window.StudioOutput={
 begin(name,size){return size<=115000000&&prompt('open',name)==='ok'},
 append(data){return prompt('data',data)==='ok'},
 finish(){if(prompt('finish','')!=='ok')throw Error('Export failed')},
 cancel(){prompt('cancel','')}
};
