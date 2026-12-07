package cl.duocuc.rinconsur.user.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import cl.duocuc.rinconsur.user.data.entity.AuditoriaUsuarioEntity;
import cl.duocuc.rinconsur.user.data.entity.UsuarioEntity;
import cl.duocuc.rinconsur.user.data.repository.AuditoriaUsuarioRepository;
import cl.duocuc.rinconsur.user.data.repository.UsuarioRepository;
import cl.duocuc.rinconsur.user.dto.ActividadUsuario;
import cl.duocuc.rinconsur.user.dto.PaginaUsuariosResponse;
import cl.duocuc.rinconsur.user.dto.PerfilRequest;
import cl.duocuc.rinconsur.user.dto.PerfilResponse;
import cl.duocuc.rinconsur.user.dto.UsuarioRequest;
import cl.duocuc.rinconsur.user.dto.UsuarioResponse;
import cl.duocuc.rinconsur.user.model.Rol;
import cl.duocuc.rinconsur.user.exception.CorreoRegistradoException;
import cl.duocuc.rinconsur.user.exception.UsuarioNoEncontradoException;

@Service
@Transactional(readOnly = true)
public class UsuarioService {

    private final UsuarioRepository repositorio;
    private final AuditoriaUsuarioRepository auditoria;

    private final FotosPerfil fotos;

    public UsuarioService(UsuarioRepository repositorio, AuditoriaUsuarioRepository auditoria, FotosPerfil fotos) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.fotos = fotos;
    }

    public PaginaUsuariosResponse obtenerUsuarios(int pagina, int cantidad, String buscar, Rol rol, Boolean activo) {
        Page<UsuarioEntity> resultado = repositorio.directorio(
                buscar == null ? "" : normalizar(buscar), rol, activo, PageRequest.of(pagina, cantidad, Sort.by("id")));
        List<UsuarioResponse> usuarios = resultado.map(this::respuesta).getContent();

        return new PaginaUsuariosResponse(
                usuarios,
                resultado.getNumber(),
                resultado.getTotalPages(),
                resultado.getTotalElements());
    }

    public UsuarioResponse obtenerUsuario(long id) {
        return respuesta(buscar(id));
    }

    public UsuarioResponse obtenerUsuarioPorCorreo(String correo) {
        UsuarioEntity usuario = repositorio.findByCorreo(normalizar(correo));
        if (usuario == null || usuario.isEliminado()) {
            throw new UsuarioNoEncontradoException();
        }

        return respuesta(usuario);
    }

    @Transactional
    public UsuarioResponse crearUsuario(UsuarioRequest datos, Long actor) {
        String correo = normalizar(datos.correo());
        String apellido = datos.apellido();
        String telefono = datos.telefono() == null ? "" : datos.telefono();
        UsuarioEntity existente = repositorio.findByCorreo(correo);
        if (existente != null) {
            if (datos.altaPendiente() && !existente.isEliminado() && existente.isAltaPendiente()
                    && existente.getNombre().equals(datos.nombre())
                    && existente.getApellido().equals(apellido) && existente.getTelefono().equals(telefono)
                    && existente.getRol() == datos.rol()) {
                return respuesta(existente);
            }
            throw new CorreoRegistradoException();
        }

        UsuarioEntity usuario = new UsuarioEntity(
                null,
                datos.nombre().strip(),
                correo,
                datos.rol(),
                !datos.altaPendiente() && (datos.activo() == null || datos.activo()),
                apellido,
                telefono,
                null,
                null);

        usuario.setAltaPendiente(datos.altaPendiente());
        UsuarioResponse creado = respuesta(repositorio.saveAndFlush(usuario));
        registrar(actor, "USUARIO_CREADO", creado.id());
        return creado;
    }

    @Transactional
    public UsuarioResponse actualizarUsuario(long id, UsuarioRequest datos, Long actor) {
        List<UsuarioEntity> administradores = repositorio.bloquearAdministradoresActivos();
        UsuarioEntity usuario = buscar(id);
        if (datos.rol() != Rol.ADMINISTRADOR) {
            protegerUltimoAdministrador(usuario, administradores);
        }
        String correo = normalizar(datos.correo());

        if (repositorio.existsByCorreoAndIdNot(correo, id)) {
            throw new CorreoRegistradoException();
        }

        if (usuario.isAltaPendiente()) {
            throw new CorreoRegistradoException();
        }
        usuario.setNombre(datos.nombre().strip());
        usuario.setApellido(datos.apellido());
        if (datos.telefono() != null) {
            usuario.setTelefono(datos.telefono());
        }
        usuario.setCorreo(correo);
        usuario.setRol(datos.rol());

        UsuarioResponse actualizado = respuesta(repositorio.saveAndFlush(usuario));
        registrar(actor, "USUARIO_ACTUALIZADO", id);
        return actualizado;
    }

    @Transactional
    public UsuarioResponse cambiarEstado(long id, boolean activo, Long actor) {
        return cambiarEstado(id, activo, actor, false);
    }

    @Transactional
    public UsuarioResponse cambiarEstado(long id, boolean activo, Long actor, boolean confirmarAlta) {
        List<UsuarioEntity> administradores = activo ? List.of() : repositorio.bloquearAdministradoresActivos();
        UsuarioEntity usuario = buscar(id);
        if (!activo) {
            protegerUltimoAdministrador(usuario, administradores);
        }
        if (confirmarAlta && !usuario.isAltaPendiente()) {
            if (usuario.getActivo()) {
                return respuesta(usuario);
            }
            throw new CorreoRegistradoException();
        }
        if (usuario.isAltaPendiente()) {
            if (!confirmarAlta || !activo) {
                throw new CorreoRegistradoException();
            }
            usuario.setAltaPendiente(false);
        }
        if (usuario.getActivo() == activo) {
            return respuesta(usuario);
        }

        usuario.setActivo(activo);

        UsuarioResponse actualizado = respuesta(repositorio.saveAndFlush(usuario));
        String accion = activo ? "USUARIO_ACTIVADO" : "USUARIO_DESACTIVADO";
        registrar(actor, accion, id);
        return actualizado;
    }

    @Transactional
    public void eliminarUsuario(long id, long actor) {
        List<UsuarioEntity> administradores = repositorio.bloquearAdministradoresActivos();
        if (administradores.stream().noneMatch(admin -> admin.getId() == actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Se requiere un administrador activo");
        }
        if (id == actor) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No puedes eliminar tu propia cuenta");
        }
        UsuarioEntity usuario = buscar(id);
        protegerUltimoAdministrador(usuario, administradores);
        usuario.setEliminado(true);
        usuario.setActivo(false);
        usuario.setAltaPendiente(false);
        repositorio.saveAndFlush(usuario);
        registrar(actor, "USUARIO_ELIMINADO", id);
    }

    private void protegerUltimoAdministrador(UsuarioEntity usuario, List<UsuarioEntity> administradores) {
        if (usuario.getActivo() && usuario.getRol() == Rol.ADMINISTRADOR && administradores.size() <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Debe conservarse al menos un administrador activo");
        }
    }

    public List<ActividadUsuario> actividadUsuarios() {
        return auditoria
                .findTop100ByOrderByFechaDescIdDesc()
                .stream()
                .map(actividad -> new ActividadUsuario(
                        "usuario-" + actividad.getId(),
                        actividad.getActor(),
                        actividad.getAccion(),
                        Long.toString(actividad.getReferencia()),
                        actividad.getFecha()))
                .toList();
    }

    public PerfilResponse perfil(long id) {
        return perfil(buscar(id));
    }

    @Transactional
    public PerfilResponse actualizarPerfil(long id, PerfilRequest datos) {
        UsuarioEntity usuario = buscar(id);
        String correo = normalizar(datos.correo());

        if (repositorio.existsByCorreoAndIdNot(correo, id)) {
            throw new CorreoRegistradoException();
        }
        if (datos.foto() == null) {
            if (usuario.getFotoArchivo() != null || usuario.getFoto() != null) {
                usuario.setFotoArchivo("");
            }
        } else if (!datos.foto().equals(fotoActual(usuario))) {
            usuario.setFotoArchivo(fotos.guardar(datos.foto()));
        }

        usuario.setNombre(datos.nombre().strip());
        usuario.setApellido(datos.apellido().strip());
        usuario.setCorreo(correo);
        if (datos.telefono() != null) {
            usuario.setTelefono(datos.telefono());
        }

        return perfil(repositorio.saveAndFlush(usuario));
    }

    private void registrar(Long actor, String accion, long referencia) {
        if (actor == null) {
            return;
        }

        UsuarioEntity cuenta = buscar(actor);
        AuditoriaUsuarioEntity registro = new AuditoriaUsuarioEntity(
                null,
                actor,
                cuenta.getNombre(),
                accion,
                referencia,
                OffsetDateTime.now());
        auditoria.save(registro);
    }

    private String fotoActual(UsuarioEntity usuario) {
        String referencia = usuario.getFotoArchivo();
        if (referencia == null) {
            return usuario.getFoto();
        }
        return referencia.isEmpty() ? null : fotos.leer(referencia);
    }

    private PerfilResponse perfil(UsuarioEntity usuario) {
        return new PerfilResponse(
                usuario.getId(),
                usuario.getNombre(),
                usuario.getApellido(),
                usuario.getCorreo(),
                usuario.getTelefono(),
                usuario.getRol(),
                usuario.getActivo(),
                fotoActual(usuario));
    }

    private UsuarioResponse respuesta(UsuarioEntity usuario) {
        return new UsuarioResponse(
                usuario.getId(),
                usuario.getNombre(),
                usuario.getCorreo(),
                usuario.getRol(),
                usuario.getActivo(),
                usuario.getApellido());
    }

    private UsuarioEntity buscar(long id) {
        return repositorio
                .findById(id)
                .filter(usuario -> !usuario.isEliminado())
                .orElseThrow(UsuarioNoEncontradoException::new);
    }

    private String normalizar(String correo) {
        return correo.strip().toLowerCase(Locale.ROOT);
    }
}
