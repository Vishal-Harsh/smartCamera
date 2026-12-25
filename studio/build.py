from pathlib import Path
root=Path(__file__).resolve().parent
read=lambda name:(root/name).read_text(encoding='utf-8')
page=read('index.html').replace('/*CSS*/',read('style.css'))
page=page.replace('/*ENGINE*/',read('engine.js')).replace('/*STACK*/',read('stack.js'))
page=page.replace('/*APP*/','\n'.join(read(k+'.js') for k in ['resolution','enhance','fusion','imaging','app','tools','hindi','director','local','motion','capture','export']))
target=root.parent/'app/src/main/assets/Studio.html'
target.parent.mkdir(parents=True,exist_ok=True)
target.write_text(page,encoding='utf-8')
print(target)