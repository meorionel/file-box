# 合并到现有 NixOS 模块，按实际 Wi-Fi 接口名修改 wlp9s0。
# 只放行 File Box 所需的局域网入站端口；不调整 VPN、路由或防火墙开关。
{ ... }:
{
  networking.firewall.interfaces."wlp9s0" = {
    allowedUDPPorts = [ 5353 ];
    allowedTCPPorts = [ 38457 ];
  };
}
