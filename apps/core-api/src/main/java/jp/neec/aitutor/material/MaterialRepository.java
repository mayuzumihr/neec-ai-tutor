package jp.neec.aitutor.material;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MaterialRepository extends JpaRepository<Material, Long> {
    List<Material> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Material> findByIdAndUserId(Long id, Long userId);

    Optional<Material> findByUserIdAndSha256(Long userId, String sha256);
}
