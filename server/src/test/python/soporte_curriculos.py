"""PDFs sintéticos y clientes HTTP para un clúster PostgreSQL descartable."""
from itertools import count
import json
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request

from soporte_chat import cliente
from verificar_contratacion import CLAVE, POSTULANTES, correo, preparar_datos


RAIZ = Path(__file__).resolve().parents[4]


def crear_pdf(texto='CV de prueba', paginas=2, activo=False):
    contenido = texto.replace('\\', '\\\\').replace('(', '\\(').replace(')', '\\)')
    fuente = 3 + paginas * 2
    accion = fuente + 1
    objetos = [f'<< /Type /Catalog /Pages 2 0 R {f"/OpenAction {accion} 0 R" if activo else ""} >>'.encode(),
               f'<< /Type /Pages /Count {paginas} /Kids [{" ".join(f"{3 + indice * 2} 0 R" for indice in range(paginas))}] >>'.encode()]
    for indice in range(paginas):
        flujo = f'BT /F1 14 Tf 50 750 Td ({contenido} - pagina {indice + 1}) Tj ET'.encode('cp1252')
        objetos.extend([f'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 {fuente} 0 R >> >> /Contents {4 + indice * 2} 0 R >>'.encode(),
                        f'<< /Length {len(flujo)} >>\nstream\n'.encode() + flujo + b'\nendstream'])
    objetos.append(b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>')
    if activo:
        objetos.append(rb"<< /Type /Action /S /JavaScript /JS (app.alert\('prueba'\);) >>")
    salida = bytearray(b'%PDF-1.7\n%\xe2\xe3\xcf\xd3\n')
    posiciones = [0]
    for identificador, objeto in enumerate(objetos, 1):
        posiciones.append(len(salida))
        salida.extend(f'{identificador} 0 obj\n'.encode() + objeto + b'\nendobj\n')
    inicio = len(salida)
    salida.extend(f'xref\n0 {len(posiciones)}\n0000000000 65535 f \n'.encode())
    for posicion in posiciones[1:]:
        salida.extend(f'{posicion:010d} 00000 n \n'.encode())
    salida.extend(f'trailer\n<< /Size {len(posiciones)} /Root 1 0 R >>\nstartxref\n{inicio}\n%%EOF\n'.encode())
    return bytes(salida)


def preparar_privado(entorno):
    entorno.preparar_esquema(None, preparar_datos)
    huella_antes = entorno.sql("SELECT md5(jsonb_agg(to_jsonb(a) ORDER BY id_application)::text) FROM applications a")
    entorno.sql('ALTER SCHEMA public RENAME TO primerpaso; CREATE SCHEMA public; ' +
                ' '.join(f'CREATE ROLE {rol} NOLOGIN;' for rol in ('anon', 'authenticated', 'service_role', 'authenticator')) +
                ' REVOKE ALL ON SCHEMA primerpaso FROM PUBLIC,anon,authenticated,service_role,authenticator;')
    instalador = (RAIZ / 'db/supabase/01_inicializar.sql').read_text(encoding='utf-8-sig')
    permisos = instalador[instalador.index('CREATE ROLE primerpaso_app'):]
    entorno.sql('SET search_path TO primerpaso, pg_temp; BEGIN;\n' + permisos)
    for _ in range(2):
        actualizacion = (RAIZ / 'db/supabase/05_curriculos_pdf.sql').read_text(encoding='utf-8')
        migracion = (RAIZ / 'db/migraciones/V005__curriculos_pdf.sql').read_text(encoding='utf-8')
        entorno.sql(actualizacion.replace('\\ir ../migraciones/V005__curriculos_pdf.sql', migracion))
    entorno.sql(f"ALTER ROLE primerpaso_app LOGIN PASSWORD '{entorno.clave}';")
    entorno.sql((RAIZ / 'db/supabase/02_verificar.sql').read_text(encoding='utf-8-sig'))
    assert entorno.sql('SET search_path TO primerpaso; SELECT md5(jsonb_agg(to_jsonb(a) ORDER BY id_application)::text) FROM applications a') == huella_antes
    entorno.sql("""SET search_path TO primerpaso;
        INSERT INTO jobs(company_id_job, creator_user_id_job, career_id_job, title_job, description_job,
            work_mode_job, status_job, published_at_job, expires_at_job)
        SELECT e.id_company, u.id_user, (SELECT min(id_career) FROM careers), 'Vacante CV ' || numero,
            'Prueba de curriculos seguros', 'remota', 'publicada', now(), now() + interval '1 day'
        FROM companies e CROSS JOIN users u CROSS JOIN generate_series(1, 4) numero
        WHERE e.trade_name_company = 'Empresa QA' AND u.email_user = 'empresa.contratacion@example.test';""")


class Api:
    direcciones = count(10)

    def __init__(self, entorno, cuenta=None):
        self.entorno = entorno
        self.navegador = cliente()
        self.ip = f'198.51.100.{next(self.direcciones)}'
        self.cabeceras = {}
        if cuenta:
            self.llamar('/api/sesion', 'POST', {'correo': correo(cuenta), 'contrasena': CLAVE,
                        'tipoCuenta': 'postulante' if cuenta in POSTULANTES else 'empresa'})

    def llamar(self, ruta, metodo='GET', datos=None, esperado=200, csrf=True, tipo=None):
        cabeceras = {'CF-Connecting-IP': self.ip, 'Accept': '*/*', 'Origin': self.entorno.url}
        if metodo not in ('GET', 'HEAD') and csrf:
            cabeceras['X-CSRF-Token'] = self.llamar('/api/sesion/seguridad')['tokenCsrf']
        if isinstance(datos, dict):
            datos = json.dumps(datos).encode()
            tipo = 'application/json'
        if tipo:
            cabeceras['Content-Type'] = tipo
        solicitud = Request(self.entorno.url + ruta, data=datos, method=metodo, headers=cabeceras)
        try:
            respuesta = self.navegador.open(solicitud, timeout=25)
        except HTTPError as error:
            respuesta = error
        with respuesta:
            cuerpo = respuesta.read()
            self.cabeceras = respuesta.headers
            assert respuesta.status == esperado, (metodo, ruta, respuesta.status, esperado, cuerpo[:300])
            assert respuesta.headers.get('Cache-Control') == 'no-store'
            if cuerpo and 'application/json' in respuesta.headers.get('Content-Type', ''):
                return json.loads(cuerpo)
            return cuerpo

    def subir(self, pdf, esperado=201, **opciones):
        return self.llamar('/api/curriculos', 'POST', pdf, esperado, tipo='application/pdf', **opciones)

    def cookies(self):
        almacen = next(manejador.cookiejar for manejador in self.navegador.handlers if hasattr(manejador, 'cookiejar'))
        return '; '.join(f'{cookie.name}={cookie.value}' for cookie in almacen)


def sql_privado(entorno, consulta):
    return entorno.sql('SET search_path TO primerpaso, pg_temp;\n' + consulta)
