import sys, pathlib
src = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
logo = ('<svg width="40" height="40" viewBox="0 0 40 40" fill="none" stroke="#404040" stroke-width="3.6">'
        '<circle cx="14" cy="14" r="9"/><circle cx="26" cy="14" r="9"/><circle cx="14" cy="26" r="9"/><circle cx="26" cy="26" r="9"/></svg>')
out = src.replace("@@LOGO@@", logo).replace("@@FECHA@@", sys.argv[3]).replace("@@PRUEBAS@@", sys.argv[4])
pathlib.Path(sys.argv[2]).write_text(out, encoding="utf-8")
