package com.shiguang.takeout;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 按编号查询账号，并把结果打印到控制台（对应接口 GET /admin/employee/{id}）。
 *
 * 在 IDEA 里运行：
 *   右键本文件 → Run 'DbQueryDemo.main()'
 *   控制台先查 id=4（wangwu），再查 id=999（查不到，模拟 data=null）。
 *
 * 也可以带参数运行，查任意编号：Run Configuration 里 Program arguments 填 3
 *
 * 说明：这是临时演示类，放在 src/test 下，不影响 src/main 里的业务代码，不需要了可以直接删。
 */
public class DbQueryDemo {

    private static final String URL = "jdbc:mysql://localhost:3306/takeout_auth"
            + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
            + "&useSSL=false&allowPublicKeyRetrieval=true";
    private static final String USER = "root";
    private static final String PASSWORD = "hjl051103";

    private static final String SQL =
            "select id, username, name, phone, role, status from employee where id = ?";

    public static void main(String[] args) throws Exception {
        long id = args.length > 0 ? Long.parseLong(args[0]) : 4;
        try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD)) {
            queryById(conn, id);
            System.out.println();
            // 演示查不到的情况：接口那边返回的是 code=200、data=null，这里打印「查无此账号」
            queryById(conn, 4);
        }
    }

    private static void queryById(Connection conn, long id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SQL)) {
            ps.setLong(1, id);
            System.out.println("SQL> " + SQL + "   [参数 id=" + id + "]");

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    System.out.println("编号 " + id + "：查无此账号（接口返回 data = null）");
                    return;
                }
                System.out.println("--------------------------------------------");
                System.out.println("编号  : " + rs.getLong("id"));
                System.out.println("账号  : " + rs.getString("username"));
                System.out.println("姓名  : " + rs.getString("name"));
                System.out.println("手机号: " + rs.getString("phone"));
                System.out.println("角色  : " + rs.getString("role"));
                System.out.println("状态  : " + rs.getInt("status") + "（1 启用 / 0 停用）");
                System.out.println("--------------------------------------------");
            }
        }
    }
}
