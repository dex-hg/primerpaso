"""Flujo real de CVs, permisos JDBC/RLS y cuotas, sin tocar Supabase ni la BD local."""
import argparse
from http.client import HTTPConnection
import json
from pathlib import Path
from time import sleep

from entorno_contratacion import entorno_contratacion
from soporte_curriculos import Api, CLAVE, crear_pdf, preparar_privado, sql_privado


def comprobar_flujo(entorno):
    assert sql_privado(entorno, """SELECT NOT has_table_privilege('primerpaso_app','archivos_curriculo','DELETE')
        AND NOT has_any_column_privilege('primerpaso_app','archivos_curriculo','UPDATE')
        AND NOT has_table_privilege('anon','archivos_curriculo','SELECT')
        AND NOT has_schema_privilege('authenticated','primerpaso','USAGE')""") == 't'
    cuentas = {nombre: Api(entorno, nombre) for nombre in ('ana', 'bruno', 'carla', 'diego', 'eva', 'empresa', 'reclutador', 'ajena')}
    ana, bruno, carla, diego, eva = (cuentas[nombre] for nombre in ('ana', 'bruno', 'carla', 'diego', 'eva'))
    empresa, reclutador, ajena = (cuentas[nombre] for nombre in ('empresa', 'reclutador', 'ajena'))
    vacantes = json.loads(sql_privado(entorno, "SELECT json_agg(id_job ORDER BY id_job) FROM jobs WHERE title_job LIKE 'Vacante CV %'"))
    pdf = crear_pdf('Ana - experiencia <script> de prueba', activo=True)
    Api(entorno).subir(pdf, 401, csrf=False)
    empresa.subir(pdf, 403)
    bruno.subir(pdf, 403, csrf=False)
    assert ana.llamar('/api/curriculos') == []

    curriculo = ana.subir(pdf)
    identificador = curriculo['id']
    assert curriculo['paginas'] == 2 and '<script>' in curriculo['texto']
    assert ana.subir(pdf)['id'] == identificador, 'Los reintentos deben reutilizar el mismo CV.'
    propio = f'/api/curriculos/{identificador}'
    assert ana.llamar(propio)['id'] == identificador
    imagen = ana.llamar(propio + '/paginas/1')
    assert imagen.startswith(b'\xff\xd8') and ana.cabeceras['Content-Type'] == 'image/jpeg'
    limpio = ana.llamar(propio + '/pdf')
    assert limpio.startswith(b'%PDF-') and limpio != pdf and b'app.alert' not in limpio
    assert ana.cabeceras['Content-Disposition'] == 'attachment; filename="CV.pdf"'
    assert ana.cabeceras['X-Content-Type-Options'] == 'nosniff'
    assert ana.cabeceras['X-Frame-Options'] == 'DENY'
    assert ana.cabeceras['Cross-Origin-Resource-Policy'] == 'same-origin'
    bruno.llamar(propio, esperado=404)
    empresa.llamar(propio, esperado=403)

    postulacion = ana.llamar('/api/postulaciones', 'POST', {'idVacante': vacantes[0],
        'cartaPresentacion': 'Me interesa esta convocatoria.', 'idCurriculo': identificador}, 201)
    id_postulacion = postulacion['postulacion']['id']
    ruta = f'/api/postulaciones/{id_postulacion}/curriculo'
    assert postulacion['idCurriculo'] == identificador
    assert empresa.llamar(ruta)['id'] == identificador
    assert reclutador.llamar(ruta + '/paginas/2').startswith(b'\xff\xd8')
    assert empresa.llamar(ruta + '/pdf') == limpio
    for actor in (bruno, ajena):
        for sufijo in ('', '/paginas/1', '/pdf'):
            actor.llamar(ruta + sufijo, esperado=404)
    Api(entorno).llamar(ruta + '/pdf', esperado=401)
    bruno.llamar('/api/postulaciones', 'POST', {'idVacante': vacantes[0], 'cartaPresentacion': 'Prueba ajena.',
                 'idCurriculo': identificador}, 404)
    assert sql_privado(entorno, f'SELECT count(*) FROM applications WHERE job_id_application={vacantes[0]}') == '1'
    sin_cv = bruno.llamar('/api/postulaciones', 'POST', {'idVacante': vacantes[0], 'cartaPresentacion': 'Sin CV.'}, 201)
    assert sin_cv['idCurriculo'] is None
    empresa.llamar(f"/api/postulaciones/{sin_cv['postulacion']['id']}/curriculo", esperado=404)
    vista = empresa.llamar(f'/panel/empresa/postulaciones/{id_postulacion}').decode()
    assert 'Previsualizar CV' in vista and 'data-ruta-curriculo' in vista
    assert 'frame-src' not in vista and '<iframe' not in vista
    nueva = ana.subir(crear_pdf('Ana - nueva version'))
    assert nueva['id'] != identificador and empresa.llamar(ruta + '/pdf') == limpio
    ana.llamar(propio, 'DELETE', esperado=409)
    ana.llamar(f"/api/curriculos/{nueva['id']}", 'DELETE', esperado=204)
    assert ana.llamar('/api/curriculos')[0]['enUso'] is True
    assert len(ana.llamar('/api/curriculos')) == 1
    print('CV enviado, copia inmutable, permisos y descarga: correctos.', flush=True)

    # Se prueban límites antes de recibir cuerpos grandes, además de streaming sin Content-Length.
    token = carla.llamar('/api/sesion/seguridad')['tokenCsrf']
    conexion = HTTPConnection('127.0.0.1', entorno.puerto_web, timeout=15)
    conexion.putrequest('POST', '/api/curriculos')
    for nombre, valor in {'Content-Type': 'application/pdf', 'Content-Length': str(2 * 1024 * 1024 + 1),
        'Cookie': carla.cookies(), 'X-CSRF-Token': token, 'CF-Connecting-IP': carla.ip, 'Connection': 'close'}.items():
        conexion.putheader(nombre, valor)
    conexion.endheaders()
    respuesta = conexion.getresponse()
    assert respuesta.status == 413
    respuesta.read()
    conexion.close()
    conexion = HTTPConnection('127.0.0.1', entorno.puerto_web, timeout=20)
    conexion.request('POST', '/api/curriculos', iter([b'%PDF-1.7\n', b'0' * (2 * 1024 * 1024)]),
                     {'Content-Type': 'application/pdf', 'Cookie': carla.cookies(), 'X-CSRF-Token': token,
                      'CF-Connecting-IP': carla.ip}, encode_chunked=True)
    respuesta = conexion.getresponse()
    assert respuesta.status == 413
    respuesta.read()
    conexion.close()
    diego.subir(b'MZ no es un PDF', 422)
    diego.subir(b'%PDF-1.7\ntruncado', 422)
    diego.subir(b'', 422)
    diego.subir(crear_pdf(paginas=6), 422)
    diego.llamar('/api/curriculos', 'POST', b'no pdf', 415, tipo='text/html')
    diego.subir(pdf, 429)
    assert int(diego.cabeceras['Retry-After']) > 0
    assert diego.llamar('/api/curriculos') == []
    bruno.llamar('/api/postulaciones', 'POST', b' ' * 65537, 413, tipo='application/json')

    abandonado = eva.subir(crear_pdf('Carga que caducara'))['id']
    sql_privado(entorno, f"UPDATE resumes SET uploaded_at_resume=now()-interval '25 hours' WHERE id_resume={abandonado}")
    assert eva.llamar('/api/curriculos') == []
    eva.llamar(f'/api/curriculos/{abandonado}', esperado=404)
    eva.subir(crear_pdf('Carga posterior'))
    assert sql_privado(entorno, f'SELECT count(*) FROM resumes WHERE id_resume={abandonado}') == '0'
    assert sql_privado(entorno, f'SELECT count(*) FROM paginas_curriculo WHERE id_curriculo={abandonado}') == '0'
    print('Tamaño, streaming, PDF inválido, frecuencia y caducidad: correctos.', flush=True)

    # Cuotas con metadatos sintéticos; no se llena realmente el disco ni se inserta en Supabase.
    sql_privado(entorno, """INSERT INTO resumes(candidate_id_resume, storage_key_resume, original_name_resume,
        mime_type_resume,size_bytes_resume) SELECT c.id_candidate,'qa-cuota/'||numero,'CV.pdf','application/pdf',1
        FROM candidates c CROSS JOIN generate_series(1,26) numero WHERE c.first_name_candidate='fabio';
        INSERT INTO archivos_curriculo(id_curriculo,id_postulante,huella_original,pdf,paginas,texto,bytes_almacenados)
        SELECT r.id_resume,r.candidate_id_resume,repeat(md5(r.storage_key_resume),2),decode('25','hex'),1,'',4194304
        FROM resumes r WHERE r.storage_key_resume LIKE 'qa-cuota/%';""")
    carla.subir(crear_pdf('Cuota global'), 503)
    fabio = Api(entorno, 'fabio')
    fabio.subir(crear_pdf('Cuota personal'), 409)
    sql_privado(entorno, "DELETE FROM resumes WHERE storage_key_resume LIKE 'qa-cuota/%'")
    version = ana.llamar(f'/api/postulaciones/{id_postulacion}')['postulacion']['version']
    ana.llamar(f'/api/postulaciones/{id_postulacion}/retirar', 'POST', {'version': version}, 204)
    for sufijo in ('', '/paginas/1', '/pdf'):
        empresa.llamar(ruta + sufijo, esperado=404)
    assert ana.llamar(ruta + '/pdf') == limpio
    sql_privado(entorno, "UPDATE company_members SET active_company_member=false WHERE user_id_company_member="
                "(SELECT id_user FROM users WHERE email_user='reclutador.contratacion@example.test')")
    reclutador.llamar(ruta + '/paginas/1', esperado=401)
    print('Cuotas, retirada y revocación de membresía: correctos.', flush=True)
    return vacantes, id_postulacion


def ejecutar_verificacion():
    argumentos = argparse.ArgumentParser()
    argumentos.add_argument('--visual', action='store_true', help='Conserva temporalmente el servidor para revisión en navegador.')
    opciones = argumentos.parse_args()
    with entorno_contratacion() as entorno:
        preparar_privado(entorno)
        variables = {'PRIMERPASO_BD_URL': f'jdbc:postgresql://127.0.0.1:{entorno.puerto}/qa_contratacion?currentSchema=primerpaso',
                     'PRIMERPASO_BD_USUARIO': 'primerpaso_app', 'PRIMERPASO_BD_CLAVE': entorno.clave,
                     'PRIMERPASO_SEGURIDAD_PROXY_RENDER': 'true'}
        with entorno.servidor(variables_extra=variables):
            vacantes, id_postulacion = comprobar_flujo(entorno)
            if opciones.visual:
                # Exclusivamente datos sintéticos en un servidor de loopback que se elimina al finalizar.
                sql_privado(entorno, "UPDATE applications SET status_application='enviada' WHERE id_application=" + str(id_postulacion))
                control = entorno.temporal / 'cerrar-visual'
                print(json.dumps({'url': entorno.url, 'postulacion': id_postulacion, 'vacante': vacantes[1],
                                  'correo': 'empresa.contratacion@example.test', 'clave_temporal': CLAVE,
                                  'terminar_creando_archivo': str(control)}), flush=True)
                for _ in range(240):
                    if control.exists():
                        break
                    sleep(5)
                else:
                    raise RuntimeError('La revisión visual excedió el plazo de 20 minutos.')
    print('Verificación de CVs completada; clúster y servidor descartables eliminados.', flush=True)


if __name__ == '__main__':
    ejecutar_verificacion()
