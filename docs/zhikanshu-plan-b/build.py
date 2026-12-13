from pathlib import Path
import re
base=Path(__file__).resolve().parent
css='\n'.join((base/'src'/n).read_text(encoding='utf-8') for n in ['base.css','sources.css','reader.css'])
js='\n'.join((base/'src'/n).read_text(encoding='utf-8') for n in ['icons.js','brand.js','data.js','app.js','sources.js','reader.js'])+'\nApp.start();'
assert not re.search(r'</script',js,re.I), 'Unsafe inline script delimiter'
html=(base/'template.html').read_text(encoding='utf-8').replace('/*__CSS__*/',css).replace('/*__JS__*/',js)
(base/'dist').mkdir(exist_ok=True)
(base/'dist/index.html').write_text(html,encoding='utf-8')
print('Built dist/index.html')
