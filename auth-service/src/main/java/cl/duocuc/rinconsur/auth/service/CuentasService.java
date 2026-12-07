package cl.duocuc.rinconsur.auth.service;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import cl.duocuc.rinconsur.auth.client.UsuarioClient;
import cl.duocuc.rinconsur.auth.client.CorreoClient;
import cl.duocuc.rinconsur.auth.dto.ActividadCuenta;
import cl.duocuc.rinconsur.auth.dto.PaginaCuentas;
import cl.duocuc.rinconsur.auth.dto.PerfilCuenta;
import cl.duocuc.rinconsur.auth.dto.PerfilDatos;
import cl.duocuc.rinconsur.auth.dto.RolCuenta;
import cl.duocuc.rinconsur.auth.dto.UsuarioDatos;
import cl.duocuc.rinconsur.auth.dto.UsuarioInterno;
import cl.duocuc.rinconsur.auth.dto.UsuarioResponse;
import cl.duocuc.rinconsur.auth.exception.ErrorCuenta;

@Service
public class CuentasService {

    private final AuthService autenticacion;
    private final UsuarioClient usuarios;

    private final CorreoClient correo;

    public CuentasService(AuthService autenticacion, UsuarioClient usuarios, CorreoClient correo) {
        this.autenticacion = autenticacion;
        this.usuarios = usuarios;
        this.correo = correo;
    }

    public PaginaCuentas listar(String identificadorUsuario, int pagina, String buscar, RolCuenta rol, Boolean activo) {
        this.administrador(identificadorUsuario);
        if (pagina < 0) {
            throw new ErrorCuenta(HttpStatus.BAD_REQUEST, "La página debe ser positiva o cero");
        }

        if (buscar != null && buscar.length() > 254) {
            throw new ErrorCuenta(HttpStatus.BAD_REQUEST, "La búsqueda no puede superar 254 caracteres");
        }
        return this.usuarios.listar(pagina, buscar, rol, activo);
    }

    public void eliminar(String identificadorUsuario, long id) {
        long actor = administrador(identificadorUsuario);
        if (actor == id) {
            throw new ErrorCuenta(HttpStatus.CONFLICT, "No puedes eliminar tu propia cuenta");
        }
        usuarios.eliminar(id, actor);
    }

    public UsuarioResponse crear(String identificadorUsuario, UsuarioDatos datos) {
        long actor = this.administrador(identificadorUsuario);
        UsuarioInterno solicitud = new UsuarioInterno(
                datos.nombre(), datos.correo(), datos.rol(), false, datos.apellido(), true, datos.telefono());
        UsuarioResponse creado = this.usuarios.crear(solicitud, actor);
        this.autenticacion.entregarCredencialInicial(creado, correo);
        return this.usuarios.confirmarAlta(creado.id(), actor);
    }

    public UsuarioResponse editar(String identificadorUsuario, long id, UsuarioDatos datos) {
        long actor = this.administrador(identificadorUsuario);
        if (actor == id && datos.rol() != RolCuenta.ADMINISTRADOR) {
            throw new ErrorCuenta(HttpStatus.CONFLICT, "No puedes quitar tu propio rol de administrador");
        }

        UsuarioInterno solicitud = new UsuarioInterno(datos.nombre(), datos.correo(), datos.rol(), null, datos.apellido(), false, datos.telefono());
        return this.usuarios.editar(id, solicitud, actor);
    }

    public UsuarioResponse estado(String identificadorUsuario, long id, boolean activo) {
        long actor = this.administrador(identificadorUsuario);
        if (actor == id && !activo) {
            throw new ErrorCuenta(HttpStatus.CONFLICT, "No puedes desactivar tu cuenta");
        }

        return this.usuarios.estado(id, activo, actor);
    }

    public List<ActividadCuenta> actividad(String identificadorUsuario) {
        this.administrador(identificadorUsuario);
        return this.usuarios.actividad();
    }

    public PerfilCuenta perfil(String identificadorUsuario) {
        return this.usuarios.perfil(this.autenticacion.obtenerUsuarioActual(identificadorUsuario).id());
    }

    public PerfilCuenta editarPerfil(String identificadorUsuario, PerfilDatos datos) {
        return this.usuarios.editarPerfil(this.autenticacion.obtenerUsuarioActual(identificadorUsuario).id(), datos);
    }

    private long administrador(String identificadorUsuario) {
        UsuarioResponse actor = this.autenticacion.obtenerUsuarioActual(identificadorUsuario);
        if (!"ADMINISTRADOR".equals(actor.rol())) {
            throw new ErrorCuenta(HttpStatus.FORBIDDEN, "Esta operación requiere el rol de administrador");
        }

        return actor.id();
    }
}
