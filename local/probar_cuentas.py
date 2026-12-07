"""Comprueba cuentas, perfil y entrega SMTP con buzones de prueba autorizados."""

import argparse
import base64
import getpass
import os
from pathlib import Path
import secrets

from probar import AUTH, GATEWAY, USERS, llamar
from probar_operaciones import crear_usuario


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("correo_administrador", help="Buzón de prueba para recibir el código")
    parser.add_argument("correo_empleado", help="Buzón de prueba para recibir la contraseña temporal")
    parser.add_argument("jpeg", type=Path, help="Imagen JPEG para el perfil de la cuenta de prueba")
    args = parser.parse_args()
    if args.correo_administrador.casefold() == args.correo_empleado.casefold():
        parser.error("Usa dos direcciones distintas que aún no estén registradas")

    foto = base64.b64encode(args.jpeg.read_bytes()).decode("ascii")
    token = {"X-Service-Token": os.environ["INTERNAL_SERVICE_TOKEN"]}
    clave = "A12" + secrets.token_urlsafe(20)
    correo = args.correo_administrador
    uid, admin = crear_usuario(token, correo, "Admin HTTP", "ADMINISTRADOR", clave)
    base = "/api/v1/auth"
    assert llamar(GATEWAY, base + "/perfil", 200, cabeceras=admin)["id"] == uid
    perfil = {"nombre": "Nombre editado", "apellido": "Pérez", "correo": correo,
              "telefono": "+56912345678", "foto": foto}
    assert llamar(GATEWAY, base + "/perfil", 200, perfil, admin, "PUT")["foto"] == foto
    assert llamar(GATEWAY, base + "/perfil", 200, cabeceras=admin)["foto"] == foto
    assert llamar(GATEWAY, base + "/admin/usuarios", 200, cabeceras=admin)["totalUsuarios"] >= 1
    otro_correo = args.correo_empleado
    otro = llamar(GATEWAY, base + "/admin/usuarios", 201,
                  {"nombre": "Usuario editable", "apellido": "Prueba", "correo": otro_correo, "rol": "OBSERVADOR"}, admin)
    temporal = getpass.getpass("Contraseña temporal recibida por el empleado: ").strip()
    assert llamar(GATEWAY, base + "/login", 200, {"correo": otro_correo, "contrasena": temporal})["usuario"]["id"] == otro["id"]
    ruta = base + f"/admin/usuarios/{otro['id']}"
    editado = {"nombre": "Ascendido", "apellido": "Prueba", "correo": otro_correo, "rol": "SUPERVISOR"}
    assert llamar(GATEWAY, ruta, 200, editado, admin, "PUT")["rol"] == "SUPERVISOR"
    llamar(GATEWAY, ruta + "/estado", 200, {"activo": False}, admin, "PUT")
    assert llamar(GATEWAY, base + "/admin/usuarios/auditoria", 200, cabeceras=admin)
    llamar(GATEWAY, base + "/login", 401, {"correo": otro_correo, "contrasena": temporal})
    nueva = "B34" + secrets.token_urlsafe(20)
    llamar(GATEWAY, base + "/contrasena", 204, {"actual": clave, "nueva": nueva}, admin, "PUT")
    llamar(GATEWAY, base + "/recuperacion", 202, {"correo": correo})
    codigo = getpass.getpass("Código de recuperación recibido por el administrador: ").strip()
    recuperada = "C56" + secrets.token_urlsafe(20)
    datos = {"codigo": codigo, "nueva": recuperada}
    llamar(GATEWAY, base + "/recuperacion", 204, datos, metodo="PUT")
    llamar(GATEWAY, base + "/recuperacion", 400, datos, metodo="PUT")
    llamar(GATEWAY, base + "/login", 200, {"correo": correo, "contrasena": recuperada})
    llamar(GATEWAY, "/internal/users", 404)
    llamar(AUTH, "/internal/credentials", 401, {"usuarioId": uid, "contrasena": clave})
    llamar(USERS, "/internal/users", 401)
    print("Perfil, alta con correo, cambio de contraseña y recuperación verificados.")


if __name__ == "__main__":
    main()
