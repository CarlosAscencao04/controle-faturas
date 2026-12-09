import hashlib, ssl, sys
from pathlib import Path
here=Path(__file__).resolve().parent
p=Path(input('Caminho do certificado PUBLICO TECHPOINT-CA.cer: ').strip().strip('"'))
raw=p.read_bytes()
if b'PRIVATE KEY' in raw:sys.exit('Recusado: arquivo de chave privada.')
if raw.startswith(b'-----BEGIN CERTIFICATE-----'):
    raw=ssl.PEM_cert_to_DER_cert(raw.decode('ascii'))
if len(raw)>20000 or not raw.startswith(b'\x30'):sys.exit('Formato de certificado invalido.')
sha=hashlib.sha256(raw).hexdigest().upper();print('SHA256 do certificado:',sha)
expected=input('SHA256 da CA exibido pelo servidor HTTPS (sem espacos): ').replace(':','').replace(' ','').strip().upper()
if expected!=sha:sys.exit('Impressao digital divergente. Nada foi copiado.')
dest=here/'app/src/main/res/raw/techpoint_ca.cer';dest.parent.mkdir(parents=True,exist_ok=True)
dest.write_bytes(raw);print('Certificado publico copiado:',dest)
