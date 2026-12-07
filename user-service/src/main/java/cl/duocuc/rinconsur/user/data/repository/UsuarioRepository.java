package cl.duocuc.rinconsur.user.data.repository;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import cl.duocuc.rinconsur.user.model.Rol;

import cl.duocuc.rinconsur.user.data.entity.UsuarioEntity;

public interface UsuarioRepository extends JpaRepository<UsuarioEntity, Long> {

    UsuarioEntity findByCorreo(String correo);

    @Query("""
            SELECT u FROM UsuarioEntity u WHERE u.eliminado = false
              AND (:rol IS NULL OR u.rol = :rol)
              AND (:activo IS NULL OR u.activo = :activo)
              AND (:buscar = '' OR LOCATE(:buscar, LOWER(u.nombre)) > 0
                OR LOCATE(:buscar, LOWER(u.apellido)) > 0
                OR LOCATE(:buscar, LOWER(u.correo)) > 0)
            """)
    Page<UsuarioEntity> directorio(String buscar, Rol rol, Boolean activo, Pageable pagina);

    @Query(value = """
            SELECT * FROM usuarios
            WHERE rol = 'ADMINISTRADOR' AND activo = TRUE AND eliminado = FALSE
            ORDER BY id FOR UPDATE
            """, nativeQuery = true)
    List<UsuarioEntity> bloquearAdministradoresActivos();

    boolean existsByCorreoAndIdNot(String correo, long id);
}
