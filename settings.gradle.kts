rootProject.name = "web-kit"

include(
    "web-kit-core",
    "web-kit-web",
    "web-kit-mvc-spring-boot-starter",
    "web-kit-webflux-spring-boot-starter",
    "web-kit-test",
)

// 다른 프로젝트가 includeBuild로 가져갈 때는 샘플을 빼서, 필요 없는 플러그인을 받지 않게 한다.
if (gradle.parent == null) {
    include("samples:shop", "samples:shop-webflux")
}
